package com.delivery.dispatch;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DriverLocationUpdated;
import com.delivery.common.event.EventPayload.DriverWentOffline;
import com.delivery.common.event.EventPayload.DriverWentOnline;
import com.delivery.common.event.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Driver events are not recorded in processed_events. Each one says what is true at a given time, so applying it
 * twice, or after a newer one, changes nothing. That saves a write for every position update.
 */
@Component
class DriverEventListener {

    private static final Logger log = LoggerFactory.getLogger(DriverEventListener.class);

    private final EventCodec codec;
    private final DriverRoster roster;

    DriverEventListener(EventCodec codec, DriverRoster roster) {
        this.codec = codec;
        this.roster = roster;
    }

    @KafkaListener(topics = Topics.DRIVERS)
    void onMessage(String message) {
        EventEnvelope event = codec.decode(message);
        switch (event.payload()) {
            case DriverWentOnline e -> roster.online(e.driverId(), e.name(), e.location(), event.occurredAt());
            case DriverWentOffline e -> roster.offline(e.driverId(), event.occurredAt());
            case DriverLocationUpdated e -> roster.moved(e.driverId(), e.location(), event.occurredAt());
            default -> log.warn("Unexpected {} on {}", event.eventType(), Topics.DRIVERS);
        }
    }
}
