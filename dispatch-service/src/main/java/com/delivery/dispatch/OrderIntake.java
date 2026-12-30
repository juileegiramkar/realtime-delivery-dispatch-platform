package com.delivery.dispatch;

import com.delivery.common.consumer.ProcessedEvents;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.CancellationRejected;
import com.delivery.common.event.EventPayload.DeliveryStage;
import com.delivery.common.event.EventPayload.DriverReleased;
import com.delivery.common.event.EventPayload.OrderCancelled;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.outbox.Outbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Applies order events to the database, each of them once. */
@Service
class OrderIntake {

    private final DispatchRepository dispatches;
    private final ProcessedEvents processedEvents;
    private final Outbox outbox;
    private final DispatchProperties properties;
    private final Clock clock;

    OrderIntake(DispatchRepository dispatches, ProcessedEvents processedEvents, Outbox outbox,
                DispatchProperties properties, Clock clock) {
        this.dispatches = dispatches;
        this.processedEvents = processedEvents;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return false if the event was processed before */
    @Transactional
    public boolean accept(EventEnvelope event, OrderCreated order) {
        if (!processedEvents.markProcessed(event)) {
            return false;
        }
        Instant now = clock.instant();
        dispatches.insertPending(order.orderId(), order.pickup(), event.occurredAt(),
                now.plus(properties.firstRetryDelay()), now.plus(properties.giveUpAfter()));
        return true;
    }

    /** @return the driver who is free again because of the cancellation */
    @Transactional
    public Optional<UUID> cancel(EventEnvelope event, OrderCancelled order) {
        if (!processedEvents.markProcessed(event)) {
            return Optional.empty();
        }
        dispatches.insertCancelled(order.orderId(), clock.instant());
        Dispatch dispatch = dispatches.findForUpdate(order.orderId()).orElseThrow();
        return switch (dispatch.status()) {
            case CANCELLED, FAILED -> Optional.empty();
            case PENDING -> {
                dispatches.markCancelled(order.orderId());
                yield Optional.empty();
            }
            case ASSIGNED -> {
                dispatches.markCancelled(order.orderId());
                outbox.append(new DriverReleased(order.orderId(), dispatch.driverId()));
                yield Optional.of(dispatch.driverId());
            }
            case PICKED_UP -> rejectCancellation(order.orderId(), DeliveryStage.PICKED_UP);
            case DELIVERED -> rejectCancellation(order.orderId(), DeliveryStage.DELIVERED);
        };
    }

    private Optional<UUID> rejectCancellation(UUID orderId, DeliveryStage stage) {
        outbox.append(new CancellationRejected(orderId, stage));
        return Optional.empty();
    }
}
