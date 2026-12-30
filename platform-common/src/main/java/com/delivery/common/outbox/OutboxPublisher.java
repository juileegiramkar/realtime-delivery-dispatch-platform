package com.delivery.common.outbox;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends one batch of stored events to Kafka and marks them as published once the brokers have acknowledged them all.
 *
 * <p>If the process stops between the acknowledgement and the commit, the batch is sent again. Delivery is therefore
 * at least once, and consumers drop the duplicates by event id.
 *
 * <p>An advisory lock lets only one replica publish at a time. Two replicas working in parallel could send the events
 * of one order in the wrong order.
 */
public class OutboxPublisher {

    private static final long LOCK_ID = 7_340_021L;

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxProperties properties;

    public OutboxPublisher(JdbcClient jdbc, KafkaTemplate<String, String> kafka, OutboxProperties properties) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.properties = properties;
    }

    /** @return how many events were published */
    @Transactional
    public int publishBatch() throws InterruptedException {
        if (!acquireLock()) {
            return 0;
        }
        List<StoredEvent> batch = jdbc.sql("""
                        SELECT id, topic, message_key, body
                        FROM outbox_events
                        WHERE published_at IS NULL
                        ORDER BY id
                        LIMIT :limit
                        """)
                .param("limit", properties.batchSize())
                .query(StoredEvent.class)
                .list();
        if (batch.isEmpty()) {
            return 0;
        }
        sendAndWait(batch);
        jdbc.sql("UPDATE outbox_events SET published_at = now() WHERE id IN (:ids)")
                .param("ids", batch.stream().map(StoredEvent::id).toList())
                .update();
        return batch.size();
    }

    @Transactional
    public int deletePublishedOlderThan(Duration age) {
        return jdbc.sql("DELETE FROM outbox_events WHERE published_at < now() - make_interval(secs => :secs)")
                .param("secs", age.toSeconds())
                .update();
    }

    /** Zero if every event has been published. */
    public Duration ageOfOldestUnpublished() {
        long seconds = jdbc.sql("""
                        SELECT COALESCE(EXTRACT(EPOCH FROM now() - min(created_at)), 0)::BIGINT
                        FROM outbox_events WHERE published_at IS NULL
                        """)
                .query(Long.class)
                .single();
        return Duration.ofSeconds(seconds);
    }

    private boolean acquireLock() {
        return jdbc.sql("SELECT pg_try_advisory_xact_lock(:id)")
                .param("id", LOCK_ID)
                .query(Boolean.class)
                .single();
    }

    private void sendAndWait(List<StoredEvent> batch) throws InterruptedException {
        CompletableFuture<?>[] sends = batch.stream()
                .map(event -> kafka.send(event.topic(), event.messageKey(), event.body()))
                .toArray(CompletableFuture[]::new);
        try {
            CompletableFuture.allOf(sends).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new OutboxPublishException("Kafka did not acknowledge the batch, it will be sent again", e);
        }
    }

    private record StoredEvent(long id, String topic, String messageKey, String body) {
    }

    static class OutboxPublishException extends RuntimeException {
        OutboxPublishException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
