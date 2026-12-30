package com.delivery.dispatch;

import com.delivery.dispatch.DriverPool.Candidate;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Gives a waiting order to the nearest free driver.
 *
 * <p>A driver is first reserved in Redis, which is fast and settles most races, and then assigned in PostgreSQL,
 * which has the final word: a unique index allows each driver only one active order.
 */
@Service
class DispatchEngine {

    private static final Logger log = LoggerFactory.getLogger(DispatchEngine.class);

    /** When other orders take every candidate of one search, the next search returns the drivers behind them. */
    private static final int MAX_SEARCHES = 3;

    private final DispatchRepository dispatches;
    private final DriverPool pool;
    private final DriverRoster roster;
    private final Assignments assignments;
    private final DispatchProperties properties;
    private final Clock clock;
    private final Timer latency;
    private final Counter lostRaces;

    DispatchEngine(DispatchRepository dispatches, DriverPool pool, DriverRoster roster, Assignments assignments,
                   DispatchProperties properties, Clock clock, MeterRegistry meters) {
        this.dispatches = dispatches;
        this.pool = pool;
        this.roster = roster;
        this.assignments = assignments;
        this.properties = properties;
        this.clock = clock;
        this.latency = Timer.builder("dispatch.assignment.latency")
                .description("Time from the creation of an order to the assignment of a driver")
                .register(meters);
        this.lostRaces = Counter.builder("dispatch.claims.lost")
                .description("Drivers that another order reserved first")
                .register(meters);
    }

    /** @return true if a driver was assigned */
    boolean tryAssign(UUID orderId) {
        Dispatch dispatch = dispatches.find(orderId).orElseThrow();
        for (int search = 0; search < MAX_SEARCHES; search++) {
            if (dispatch.status() != Dispatch.Status.PENDING) {
                return false;
            }
            List<Candidate> candidates =
                    pool.nearest(dispatch.pickup(), properties.searchRadiusKm(), properties.maxCandidates());
            if (candidates.isEmpty()) {
                return false;
            }
            for (Candidate candidate : candidates) {
                if (!pool.claim(candidate.driverId(), orderId, roster.seenSince(), properties.claimLifetime())) {
                    lostRaces.increment();
                    continue;
                }
                switch (save(dispatch, candidate)) {
                    case ASSIGNED -> {
                        return true;
                    }
                    case ORDER_NOT_WAITING -> {
                        roster.release(candidate.driverId(), orderId);
                        return false;
                    }
                    case DRIVER_NOT_FREE -> pool.dropClaim(candidate.driverId(), orderId);
                }
            }
            dispatch = dispatches.find(orderId).orElseThrow();
        }
        return false;
    }

    private Assignments.Result save(Dispatch dispatch, Candidate candidate) {
        Instant now = clock.instant();
        try {
            Assignments.Result result = assignments.save(dispatch.orderId(), candidate, now);
            if (result == Assignments.Result.ASSIGNED) {
                latency.record(Duration.between(dispatch.requestedAt(), clock.instant()));
                log.info("Order {} goes to driver {}, {} m away",
                        dispatch.orderId(), candidate.driverId(), Math.round(candidate.distanceMeters()));
            }
            return result;
        } catch (DuplicateKeyException e) {
            log.warn("Driver {} was in the pool but already has an order", candidate.driverId());
            return Assignments.Result.DRIVER_NOT_FREE;
        } catch (RuntimeException e) {
            roster.release(candidate.driverId(), dispatch.orderId());
            throw e;
        }
    }
}
