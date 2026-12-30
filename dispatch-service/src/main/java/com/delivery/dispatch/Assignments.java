package com.delivery.dispatch;

import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.outbox.Outbox;
import com.delivery.dispatch.DriverPool.Candidate;
import com.delivery.dispatch.DriverStateRepository.DriverState;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Saves an assignment and its event in one transaction. */
@Service
class Assignments {

    enum Result {
        ASSIGNED,
        /** The order was cancelled, or another replica found a driver for it first. */
        ORDER_NOT_WAITING,
        DRIVER_NOT_FREE
    }

    private final DispatchRepository dispatches;
    private final DriverStateRepository drivers;
    private final Outbox outbox;

    Assignments(DispatchRepository dispatches, DriverStateRepository drivers, Outbox outbox) {
        this.dispatches = dispatches;
        this.drivers = drivers;
        this.outbox = outbox;
    }

    @Transactional
    public Result save(UUID orderId, Candidate candidate, Instant now) {
        Optional<DriverState> driver = drivers.findOnline(candidate.driverId());
        if (driver.isEmpty()) {
            return Result.DRIVER_NOT_FREE;
        }
        if (!dispatches.assign(orderId, candidate.driverId(), candidate.distanceMeters(), now)) {
            return Result.ORDER_NOT_WAITING;
        }
        outbox.append(new DriverAssigned(orderId, candidate.driverId(), driver.get().name(),
                driver.get().location(), candidate.distanceMeters()));
        return Result.ASSIGNED;
    }
}
