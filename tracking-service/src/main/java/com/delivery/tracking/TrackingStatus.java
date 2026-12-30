package com.delivery.tracking;

import com.delivery.common.event.EventPayload;
import com.delivery.common.event.EventPayload.CancellationRejected;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.EventPayload.DispatchFailed;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.OrderCancelled;

public enum TrackingStatus {

    CREATED(0),
    ASSIGNED(1),
    PICKED_UP(2),
    DELIVERED(3),
    CANCELLED(4),
    UNASSIGNED(4);

    private final int progress;

    TrackingStatus(int progress) {
        this.progress = progress;
    }

    public boolean isActive() {
        return this == ASSIGNED || this == PICKED_UP;
    }

    public boolean isFinal() {
        return progress >= DELIVERED.progress;
    }

    /**
     * The status after an event. Order events and delivery events come from different topics, so Kafka does not
     * order them relative to each other. The status therefore never moves back, whichever event arrives first.
     */
    public TrackingStatus after(EventPayload event) {
        return switch (event) {
            case DriverAssigned e -> forwardTo(ASSIGNED);
            case DeliveryPickedUp e -> forwardTo(PICKED_UP);
            case DeliveryCompleted e -> forwardTo(DELIVERED);
            case DispatchFailed e -> this == CREATED ? UNASSIGNED : this;
            // Once an order is picked up, dispatch-service refuses the cancellation.
            case OrderCancelled e -> progress < PICKED_UP.progress ? CANCELLED : this;
            case CancellationRejected e -> this == CANCELLED ? valueOf(e.stage().name()) : this;
            default -> this;
        };
    }

    private TrackingStatus forwardTo(TrackingStatus next) {
        return next.progress > progress ? next : this;
    }
}
