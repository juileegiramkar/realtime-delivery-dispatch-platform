package com.delivery.dispatch;

import com.delivery.common.event.GeoPoint;
import com.delivery.dispatch.DriverStateRepository.DriverState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps the Redis pool in line with the database. The database decides who is free; Redis only answers quickly.
 * Every method can run twice with the same result, so a repeated event does no harm here.
 */
@Service
class DriverRoster {

    private static final Logger log = LoggerFactory.getLogger(DriverRoster.class);

    private static final int ORDERS_TO_HURRY = 20;

    private final DriverStateRepository states;
    private final DispatchRepository dispatches;
    private final DriverPool pool;
    private final DispatchProperties properties;
    private final Clock clock;

    DriverRoster(DriverStateRepository states, DispatchRepository dispatches, DriverPool pool,
                 DispatchProperties properties, Clock clock) {
        this.states = states;
        this.dispatches = dispatches;
        this.pool = pool;
        this.properties = properties;
        this.clock = clock;
    }

    void online(UUID driverId, String name, GeoPoint location, Instant at) {
        states.online(driverId, name, location, at);
        addIfFree(driverId);
    }

    void offline(UUID driverId, Instant at) {
        states.offline(driverId, at);
        if (states.findOnline(driverId).isEmpty()) {
            pool.remove(driverId);
        }
    }

    void moved(UUID driverId, GeoPoint location, Instant at) {
        if (states.move(driverId, location, at)) {
            pool.move(driverId, location, at);
        }
    }

    /** The driver has nothing more to do with this order: it is finished or cancelled, or went to someone else. */
    void release(UUID driverId, UUID orderId) {
        pool.dropClaim(driverId, orderId);
        addIfFree(driverId);
    }

    private void addIfFree(UUID driverId) {
        states.findFree(driverId, seenSince()).ifPresent(driver -> {
            pool.add(driverId, driver.location(), driver.locatedAt());
            dispatches.hurryOldestPending(clock.instant(), ORDERS_TO_HURRY);
        });
    }

    /**
     * Repairs whatever a crash or a Redis restart left behind: free drivers missing from the pool are added, and
     * drivers who should not be in it are removed.
     */
    @Scheduled(initialDelayString = "${dispatch.reconcile-initial-delay:5s}",
            fixedDelayString = "${dispatch.reconcile-interval:30s}")
    void reconcile() {
        Set<UUID> inPool = pool.members();
        List<DriverState> free = states.findAllFree(seenSince());

        int added = 0;
        for (DriverState driver : free) {
            if (!inPool.contains(driver.driverId())
                    && pool.add(driver.driverId(), driver.location(), driver.locatedAt())) {
                added++;
            }
        }
        Set<UUID> toRemove = new HashSet<>(inPool);
        free.forEach(driver -> toRemove.remove(driver.driverId()));
        toRemove.forEach(pool::remove);

        if (added > 0 || !toRemove.isEmpty()) {
            log.info("Repaired the driver pool: {} added, {} removed", added, toRemove.size());
        }
        if (added > 0) {
            dispatches.hurryOldestPending(clock.instant(), Math.max(added, ORDERS_TO_HURRY));
        }
    }

    Instant seenSince() {
        return clock.instant().minus(properties.driverStaleAfter());
    }
}
