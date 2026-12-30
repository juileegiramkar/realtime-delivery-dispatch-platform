package com.delivery.common.outbox;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;

/**
 * Stores events in the database, in the caller's transaction. An event therefore exists exactly when the change it
 * describes was committed. {@link OutboxRelay} sends it to Kafka afterwards.
 */
public class Outbox {

    private final JdbcClient jdbc;
    private final EventCodec codec;
    private final Clock clock;
    private final OutboxSignal signal;

    public Outbox(JdbcClient jdbc, EventCodec codec, Clock clock, OutboxSignal signal) {
        this.jdbc = jdbc;
        this.codec = codec;
        this.clock = clock;
        this.signal = signal;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public EventEnvelope append(EventPayload payload) {
        EventEnvelope event = EventEnvelope.of(payload, clock.instant());
        jdbc.sql("""
                        INSERT INTO outbox_events (event_id, topic, message_key, body)
                        VALUES (:id, :topic, :key, :body)
                        """)
                .param("id", event.eventId())
                .param("topic", event.eventType().topic())
                .param("key", payload.aggregateId().toString())
                .param("body", codec.encode(event))
                .update();
        wakeRelayAfterCommit();
        return event;
    }

    private void wakeRelayAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                signal.raise();
            }
        });
    }
}
