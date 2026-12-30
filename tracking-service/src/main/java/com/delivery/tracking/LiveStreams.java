package com.delivery.tracking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The open server-sent event streams of this replica. */
@Component
class LiveStreams implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(LiveStreams.class);

    private static final long STREAM_LIFETIME = Duration.ofHours(1).toMillis();

    private final TrackingQueries queries;
    private final Map<UUID, Set<SseEmitter>> streams = new ConcurrentHashMap<>();

    LiveStreams(TrackingQueries queries) {
        this.queries = queries;
    }

    SseEmitter open(UUID orderId) {
        queries.get(orderId); // answers 404 before a stream is opened

        SseEmitter stream = new SseEmitter(STREAM_LIFETIME);
        stream.onCompletion(() -> forget(orderId, stream));
        stream.onTimeout(stream::complete);
        streams.compute(orderId, (id, open) -> {
            Set<SseEmitter> set = open == null ? ConcurrentHashMap.newKeySet() : open;
            set.add(stream);
            return set;
        });
        // Read after subscribing, so that a change in between is either in this view or sent right after it.
        send(orderId, stream, queries.get(orderId));
        return stream;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        UUID orderId = UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8));
        Set<SseEmitter> open = streams.get(orderId);
        if (open == null) {
            return;
        }
        TrackingView view = queries.get(orderId);
        open.forEach(stream -> send(orderId, stream, view));
    }

    /** A comment line now and then keeps proxies from closing a quiet stream and reveals clients that are gone. */
    @Scheduled(fixedDelayString = "PT15S")
    void sendHeartbeats() {
        streams.forEach((orderId, open) -> open.forEach(stream -> {
            try {
                stream.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                forget(orderId, stream);
            }
        }));
    }

    private void send(UUID orderId, SseEmitter stream, TrackingView view) {
        try {
            stream.send(SseEmitter.event().name("tracking").data(view));
            if (view.status().isFinal()) {
                stream.complete();
            }
        } catch (IOException | IllegalStateException e) {
            log.debug("The stream for order {} is closed", orderId);
            forget(orderId, stream);
        }
    }

    private void forget(UUID orderId, SseEmitter stream) {
        streams.computeIfPresent(orderId, (id, open) -> {
            open.remove(stream);
            return open.isEmpty() ? null : open;
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class SubscriptionConfiguration {

        @Bean
        RedisMessageListenerContainer liveUpdateSubscription(RedisConnectionFactory connections, LiveStreams streams) {
            var container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connections);
            container.addMessageListener(streams, ChannelTopic.of(LiveUpdates.CHANNEL));
            return container;
        }
    }
}
