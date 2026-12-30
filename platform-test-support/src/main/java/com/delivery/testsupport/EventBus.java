package com.delivery.testsupport;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Plays the other services in a test: sends their events and records everything the service under test publishes. */
public class EventBus implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final KafkaTemplate<String, String> kafka;
    private final String bootstrapServers;
    private final EventCodec codec;
    private final Map<String, Queue<ConsumerRecord<String, String>>> recorded = new ConcurrentHashMap<>();
    private volatile boolean closed;

    EventBus(KafkaTemplate<String, String> kafka, List<String> bootstrapServers, EventCodec codec) {
        this.kafka = kafka;
        this.bootstrapServers = String.join(",", bootstrapServers);
        this.codec = codec;
    }

    /** Starts recording a topic from its first message. Calling it again does nothing. */
    public EventBus record(String topic) {
        recorded.computeIfAbsent(topic, name -> {
            var queue = new ConcurrentLinkedQueue<ConsumerRecord<String, String>>();
            Thread.ofVirtual().start(() -> consume(name, queue));
            return queue;
        });
        return this;
    }

    public EventEnvelope send(EventPayload payload) {
        return send(EventEnvelope.of(payload, Instant.now()));
    }

    public EventEnvelope send(EventEnvelope event) {
        sendRaw(event.eventType().topic(), event.payload().aggregateId().toString(), codec.encode(event));
        return event;
    }

    public void sendRaw(String topic, String key, String body) {
        kafka.send(topic, key, body).join();
    }

    /** Every recorded event of one type for one aggregate, oldest first. */
    public <T extends EventPayload> List<T> events(Class<T> type, UUID aggregateId) {
        return recorded.values().stream()
                .flatMap(Queue::stream)
                .filter(record -> aggregateId.toString().equals(record.key()))
                .map(record -> codec.decode(record.value()).payload())
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
    }

    public <T extends EventPayload> T awaitEvent(Class<T> type, UUID aggregateId) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(events(type, aggregateId)).isNotEmpty());
        return events(type, aggregateId).getFirst();
    }

    public ConsumerRecord<String, String> awaitRecord(String topic, String key) {
        record(topic);
        await().atMost(TIMEOUT).until(() -> recorded.get(topic).stream().anyMatch(r -> key.equals(r.key())));
        return recorded.get(topic).stream().filter(r -> key.equals(r.key())).findFirst().orElseThrow();
    }

    @Override
    public void close() {
        closed = true;
    }

    private void consume(String topic, Queue<ConsumerRecord<String, String>> queue) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.METADATA_MAX_AGE_CONFIG, 500);
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            while (!closed) {
                consumer.poll(Duration.ofMillis(200)).forEach(queue::add);
            }
        }
    }
}
