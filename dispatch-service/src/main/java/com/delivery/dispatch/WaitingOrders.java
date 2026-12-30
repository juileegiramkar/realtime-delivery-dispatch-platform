package com.delivery.dispatch;

import com.delivery.common.event.EventPayload.DispatchFailed;
import com.delivery.common.outbox.Outbox;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Tries again for orders that found no driver, with growing pauses, and gives up when their time is over. */
@Component
class WaitingOrders {

    private static final Logger log = LoggerFactory.getLogger(WaitingOrders.class);

    private static final int BATCH_SIZE = 50;

    private final DispatchRepository dispatches;
    private final DispatchEngine engine;
    private final Outbox outbox;
    private final TransactionTemplate transaction;
    private final DispatchProperties properties;
    private final Clock clock;

    WaitingOrders(DispatchRepository dispatches, DispatchEngine engine, Outbox outbox,
                  TransactionTemplate transaction, DispatchProperties properties, Clock clock, MeterRegistry meters) {
        this.dispatches = dispatches;
        this.engine = engine;
        this.outbox = outbox;
        this.transaction = transaction;
        this.properties = properties;
        this.clock = clock;
        Gauge.builder("dispatch.orders.waiting", dispatches, DispatchRepository::countPending)
                .description("Orders that have no driver yet")
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${dispatch.sweep-interval:500ms}")
    void sweep() {
        failExpired();
        retryDue();
    }

    private void failExpired() {
        transaction.executeWithoutResult(status -> {
            for (UUID orderId : dispatches.failExpired(clock.instant())) {
                log.warn("Giving up on order {}, no driver was found in time", orderId);
                outbox.append(new DispatchFailed(orderId, "No driver was available in time"));
            }
        });
    }

    private void retryDue() {
        List<UUID> due = dispatches.takeDue(
                clock.instant(), properties.firstRetryDelay(), properties.maxRetryDelay(), BATCH_SIZE);
        for (UUID orderId : due) {
            try {
                engine.tryAssign(orderId);
            } catch (RuntimeException e) {
                log.warn("Could not assign order {}, it will be tried again", orderId, e);
            }
        }
    }
}
