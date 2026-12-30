package com.delivery.dispatch;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.OrderCancelled;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class OrderEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderEventListener.class);

    private final EventCodec codec;
    private final OrderIntake intake;
    private final DispatchEngine engine;
    private final DriverRoster roster;

    OrderEventListener(EventCodec codec, OrderIntake intake, DispatchEngine engine, DriverRoster roster) {
        this.codec = codec;
        this.intake = intake;
        this.engine = engine;
        this.roster = roster;
    }

    @KafkaListener(topics = Topics.ORDERS)
    void onMessage(String message) {
        EventEnvelope event = codec.decode(message);
        switch (event.payload()) {
            case OrderCreated order -> {
                if (intake.accept(event, order)) {
                    assignNow(order.orderId());
                }
            }
            case OrderCancelled order -> intake.cancel(event, order)
                    .ifPresent(driverId -> roster.release(driverId, order.orderId()));
            default -> log.warn("Unexpected {} on {}", event.eventType(), Topics.ORDERS);
        }
    }

    /** The order is saved by now. If this first attempt fails, {@link WaitingOrders} makes the next one. */
    private void assignNow(UUID orderId) {
        try {
            if (!engine.tryAssign(orderId)) {
                log.info("No driver for order {} yet, it will be tried again", orderId);
            }
        } catch (RuntimeException e) {
            log.warn("First attempt to assign order {} failed, it will be tried again", orderId, e);
        }
    }
}
