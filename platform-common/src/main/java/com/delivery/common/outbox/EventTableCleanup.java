package com.delivery.common.outbox;

import com.delivery.common.consumer.ProcessedEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;

/** Keeps the two bookkeeping tables from growing forever. */
public class EventTableCleanup {

    private static final Logger log = LoggerFactory.getLogger(EventTableCleanup.class);

    private static final Duration KEEP_PUBLISHED = Duration.ofDays(3);

    /** Must stay longer than the Kafka topic retention (7 days), or an old message could be processed twice. */
    private static final Duration KEEP_PROCESSED = Duration.ofDays(14);

    private final OutboxPublisher outbox;
    private final ProcessedEvents processedEvents;

    public EventTableCleanup(OutboxPublisher outbox, ProcessedEvents processedEvents) {
        this.outbox = outbox;
        this.processedEvents = processedEvents;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void clean() {
        int published = outbox.deletePublishedOlderThan(KEEP_PUBLISHED);
        int processed = processedEvents.deleteOlderThan(KEEP_PROCESSED);
        log.debug("Removed {} published and {} processed event records", published, processed);
    }
}
