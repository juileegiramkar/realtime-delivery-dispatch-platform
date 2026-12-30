package com.delivery.order;

import com.delivery.common.consumer.ProcessedEvents;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.CancellationRejected;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.EventPayload.DispatchFailed;
import com.delivery.common.event.EventPayload.DriverAssigned;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/** Moves an order forward when dispatch-service reports progress. */
@Service
class OrderProgress {

    private static final Logger log = LoggerFactory.getLogger(OrderProgress.class);

    private final OrderRepository orders;
    private final ProcessedEvents processedEvents;
    private final Clock clock;

    OrderProgress(OrderRepository orders, ProcessedEvents processedEvents, Clock clock) {
        this.orders = orders;
        this.processedEvents = processedEvents;
        this.clock = clock;
    }

    @Transactional
    public void apply(EventEnvelope event) {
        if (!processedEvents.markProcessed(event)) {
            log.info("Skipping event {}, it was processed before", event.eventId());
            return;
        }
        switch (event.payload()) {
            case DriverAssigned e -> advance(e.orderId(), OrderStatus.ASSIGNED, e.driverId());
            case DeliveryPickedUp e -> advance(e.orderId(), OrderStatus.PICKED_UP, e.driverId());
            case DeliveryCompleted e -> advance(e.orderId(), OrderStatus.DELIVERED, e.driverId());
            case DispatchFailed e -> advance(e.orderId(), OrderStatus.UNASSIGNED, null);
            case CancellationRejected e -> undoCancellation(e);
            default -> log.debug("{} does not change an order", event.eventType());
        }
    }

    private void advance(UUID orderId, OrderStatus next, UUID driverId) {
        orders.findForUpdate(orderId).ifPresentOrElse(order -> {
            if (order.status().canAdvanceTo(next)) {
                orders.updateStatus(orderId, next, driverId, clock.instant());
            } else {
                log.info("Order {} is {}, so it does not move to {}", orderId, order.status(), next);
            }
        }, () -> log.warn("Order {} does not exist, ignoring {}", orderId, next));
    }

    /** The customer cancelled, but the driver had picked the order up a moment before. The delivery wins. */
    private void undoCancellation(CancellationRejected event) {
        orders.findForUpdate(event.orderId())
                .filter(order -> order.status() == OrderStatus.CANCELLED)
                .ifPresent(order -> orders.updateStatus(
                        order.id(), OrderStatus.valueOf(event.stage().name()), null, clock.instant()));
    }
}
