package com.delivery.dispatch;

import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.outbox.Outbox;
import com.delivery.common.web.ConflictException;
import com.delivery.common.web.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;

/** What the driver reports after an assignment. Reporting the same step twice succeeds and changes nothing. */
@Service
class Deliveries {

    private final DispatchRepository dispatches;
    private final DriverRoster roster;
    private final Outbox outbox;
    private final TransactionTemplate transaction;
    private final Clock clock;

    Deliveries(DispatchRepository dispatches, DriverRoster roster, Outbox outbox,
               TransactionTemplate transaction, Clock clock) {
        this.dispatches = dispatches;
        this.roster = roster;
        this.outbox = outbox;
        this.transaction = transaction;
        this.clock = clock;
    }

    Dispatch get(UUID orderId) {
        return dispatches.find(orderId).orElseThrow(() -> unknown(orderId));
    }

    Dispatch pickUp(UUID orderId, UUID driverId) {
        transaction.executeWithoutResult(status -> {
            Dispatch dispatch = lockFor(orderId, driverId);
            switch (dispatch.status()) {
                case ASSIGNED -> {
                    dispatches.markPickedUp(orderId, clock.instant());
                    outbox.append(new DeliveryPickedUp(orderId, driverId));
                }
                case PICKED_UP -> { }
                default -> throw new ConflictException(
                        "An order that is " + dispatch.status() + " cannot be picked up");
            }
        });
        return get(orderId);
    }

    Dispatch complete(UUID orderId, UUID driverId) {
        transaction.executeWithoutResult(status -> {
            Dispatch dispatch = lockFor(orderId, driverId);
            switch (dispatch.status()) {
                case PICKED_UP -> {
                    dispatches.markDelivered(orderId, clock.instant());
                    outbox.append(new DeliveryCompleted(orderId, driverId));
                }
                case DELIVERED -> { }
                default -> throw new ConflictException(
                        "An order that is " + dispatch.status() + " cannot be completed");
            }
        });
        // After the commit, because only then does the database say that the driver is free.
        roster.release(driverId, orderId);
        return get(orderId);
    }

    private Dispatch lockFor(UUID orderId, UUID driverId) {
        Dispatch dispatch = dispatches.findForUpdate(orderId).orElseThrow(() -> unknown(orderId));
        if (!driverId.equals(dispatch.driverId())) {
            throw new ConflictException("Order " + orderId + " is not assigned to driver " + driverId);
        }
        return dispatch;
    }

    private static NotFoundException unknown(UUID orderId) {
        return new NotFoundException("There is no dispatch for order " + orderId);
    }
}
