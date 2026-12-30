package com.delivery.common.outbox;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

import java.time.Duration;

/**
 * Reports DOWN if the relay thread is gone, or if an event has been waiting for longer than a short outage explains.
 * Both would otherwise go unnoticed, because the API keeps accepting requests.
 */
public class OutboxHealthIndicator implements HealthIndicator {

    private static final Duration LONGEST_NORMAL_WAIT = Duration.ofMinutes(1);

    private final OutboxRelay relay;
    private final OutboxPublisher publisher;

    public OutboxHealthIndicator(OutboxRelay relay, OutboxPublisher publisher) {
        this.relay = relay;
        this.publisher = publisher;
    }

    @Override
    public Health health() {
        Duration oldest = publisher.ageOfOldestUnpublished();
        boolean healthy = relay.isAlive() && oldest.compareTo(LONGEST_NORMAL_WAIT) <= 0;
        return (healthy ? Health.up() : Health.down())
                .withDetail("relayAlive", relay.isAlive())
                .withDetail("oldestUnpublishedSeconds", oldest.toSeconds())
                .build();
    }
}
