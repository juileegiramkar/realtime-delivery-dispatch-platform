package com.delivery.common.consumer;

import com.delivery.common.event.EventEnvelope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/**
 * Remembers which events this service has handled. The record is written in the same transaction as the event's
 * effects, so either both are saved or neither is, and a redelivered event changes nothing.
 */
public class ProcessedEvents {

    private final JdbcClient jdbc;

    public ProcessedEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false if the event was handled before and must be skipped */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markProcessed(EventEnvelope event) {
        return jdbc.sql("""
                        INSERT INTO processed_events (event_id, event_type)
                        VALUES (:id, :type)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("id", event.eventId())
                .param("type", event.eventType().name())
                .update() == 1;
    }

    @Transactional
    public int deleteOlderThan(Duration age) {
        return jdbc.sql("DELETE FROM processed_events WHERE processed_at < now() - make_interval(secs => :secs)")
                .param("secs", age.toSeconds())
                .update();
    }
}
