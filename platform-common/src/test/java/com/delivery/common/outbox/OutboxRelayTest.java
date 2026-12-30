package com.delivery.common.outbox;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Timeout(60)
class OutboxRelayTest {

    private static final OutboxProperties PROPERTIES =
            new OutboxProperties(10, Duration.ofMillis(20), Duration.ofMillis(20), Duration.ofSeconds(1));

    private final OutboxPublisher publisher = mock();
    private final OutboxSignal signal = new OutboxSignal();
    private final Semaphore published = new Semaphore(0);
    private OutboxRelay relay = new OutboxRelay(publisher, signal, PROPERTIES);

    @AfterEach
    void stopRelay() {
        relay.stop();
    }

    @Test
    void alwaysPublishesAfterAStart() throws Exception {
        when(publisher.publishBatch()).thenAnswer(call -> {
            published.release();
            return 0;
        });

        // Many starts, because a thread that checks its own state too early only fails now and then.
        for (int i = 0; i < 1000; i++) {
            relay = new OutboxRelay(publisher, signal, PROPERTIES);
            published.drainPermits();
            relay.start();
            signal.raise();
            assertThat(published.tryAcquire(2, TimeUnit.SECONDS)).as("start number %d", i).isTrue();
            relay.stop();
        }
    }

    @Test
    void keepsGoingAfterFailures() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        when(publisher.publishBatch()).thenAnswer(call -> {
            switch (calls.incrementAndGet()) {
                case 1 -> throw new IllegalStateException("Kafka is down");
                case 2 -> throw new NoClassDefFoundError("something worse");
                default -> published.release();
            }
            return 0;
        });

        relay.start();

        assertThat(published.tryAcquire(5, TimeUnit.SECONDS)).isTrue();
        assertThat(relay.isAlive()).isTrue();
    }

    @Test
    void publishesFullBatchesWithoutWaiting() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        when(publisher.publishBatch()).thenAnswer(call -> {
            published.release();
            return calls.incrementAndGet() < 5 ? PROPERTIES.batchSize() : 0;
        });

        relay.start();
        signal.raise();

        assertThat(published.tryAcquire(5, 5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void isNotAliveAfterStop() {
        relay.start();
        relay.stop();

        assertThat(relay.isAlive()).isFalse();
        assertThat(relay.isRunning()).isFalse();
    }
}
