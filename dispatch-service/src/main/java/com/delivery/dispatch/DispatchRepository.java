package com.delivery.dispatch;

import com.delivery.common.event.GeoPoint;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class DispatchRepository {

    private final JdbcClient jdbc;

    DispatchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insertPending(UUID orderId, GeoPoint pickup, Instant requestedAt, Instant nextAttemptAt, Instant expiresAt) {
        jdbc.sql("""
                        INSERT INTO dispatches
                            (order_id, status, pickup_lat, pickup_lng, requested_at, next_attempt_at, expires_at)
                        VALUES (:orderId, 'PENDING', :lat, :lng, :requestedAt, :nextAttemptAt, :expiresAt)
                        ON CONFLICT (order_id) DO NOTHING
                        """)
                .param("orderId", orderId)
                .param("lat", pickup.lat())
                .param("lng", pickup.lng())
                .param("requestedAt", utc(requestedAt))
                .param("nextAttemptAt", utc(nextAttemptAt))
                .param("expiresAt", utc(expiresAt))
                .update();
    }

    /** Remembers a cancellation that arrived before its order, so that the order is not dispatched later. */
    void insertCancelled(UUID orderId, Instant now) {
        jdbc.sql("""
                        INSERT INTO dispatches (order_id, status, requested_at, next_attempt_at, expires_at)
                        VALUES (:orderId, 'CANCELLED', :now, :now, :now)
                        ON CONFLICT (order_id) DO NOTHING
                        """)
                .param("orderId", orderId)
                .param("now", utc(now))
                .update();
    }

    Optional<Dispatch> find(UUID orderId) {
        return jdbc.sql("SELECT * FROM dispatches WHERE order_id = :orderId")
                .param("orderId", orderId)
                .query(DispatchRepository::map)
                .optional();
    }

    Optional<Dispatch> findForUpdate(UUID orderId) {
        return jdbc.sql("SELECT * FROM dispatches WHERE order_id = :orderId FOR UPDATE")
                .param("orderId", orderId)
                .query(DispatchRepository::map)
                .optional();
    }

    /**
     * @return false if the order no longer waits for a driver
     * @throws org.springframework.dao.DuplicateKeyException if the driver already has an active order
     */
    boolean assign(UUID orderId, UUID driverId, double distanceMeters, Instant now) {
        return jdbc.sql("""
                        UPDATE dispatches
                        SET status = 'ASSIGNED', driver_id = :driverId, distance_meters = :distance, assigned_at = :now
                        WHERE order_id = :orderId AND status = 'PENDING'
                        """)
                .param("driverId", driverId)
                .param("distance", distanceMeters)
                .param("now", utc(now))
                .param("orderId", orderId)
                .update() == 1;
    }

    void markPickedUp(UUID orderId, Instant now) {
        jdbc.sql("UPDATE dispatches SET status = 'PICKED_UP', picked_up_at = :now WHERE order_id = :orderId")
                .param("now", utc(now))
                .param("orderId", orderId)
                .update();
    }

    void markDelivered(UUID orderId, Instant now) {
        jdbc.sql("UPDATE dispatches SET status = 'DELIVERED', completed_at = :now WHERE order_id = :orderId")
                .param("now", utc(now))
                .param("orderId", orderId)
                .update();
    }

    void markCancelled(UUID orderId) {
        jdbc.sql("UPDATE dispatches SET status = 'CANCELLED' WHERE order_id = :orderId")
                .param("orderId", orderId)
                .update();
    }

    /**
     * Takes the waiting orders whose next attempt is due and schedules the attempt after that. SKIP LOCKED hands
     * each order to one replica only, and because the next attempt is already set, an order is not lost if that
     * replica stops.
     */
    List<UUID> takeDue(Instant now, Duration firstDelay, Duration maxDelay, int limit) {
        return jdbc.sql("""
                        UPDATE dispatches
                        SET attempts = attempts + 1,
                            next_attempt_at = CAST(:now AS timestamptz) + make_interval(secs =>
                                LEAST(:maxDelay, :firstDelay * power(2, LEAST(attempts, 20))))
                        WHERE order_id IN (
                            SELECT order_id FROM dispatches
                            WHERE status = 'PENDING' AND next_attempt_at <= :now
                            ORDER BY requested_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING order_id, requested_at
                        """)
                .param("now", utc(now))
                .param("firstDelay", firstDelay.toMillis() / 1000.0)
                .param("maxDelay", maxDelay.toMillis() / 1000.0)
                .param("limit", limit)
                .query((rs, row) -> new DueOrder(
                        rs.getObject("order_id", UUID.class), instant(rs, "requested_at")))
                .list().stream()
                .sorted((a, b) -> a.requestedAt().compareTo(b.requestedAt()))
                .map(DueOrder::orderId)
                .toList();
    }

    /** A driver became free, so the orders that have waited longest should not sit out their pause. */
    void hurryOldestPending(Instant now, int limit) {
        jdbc.sql("""
                        UPDATE dispatches SET next_attempt_at = :now
                        WHERE order_id IN (
                            SELECT order_id FROM dispatches
                            WHERE status = 'PENDING' AND next_attempt_at > :now
                            ORDER BY requested_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        """)
                .param("now", utc(now))
                .param("limit", limit)
                .update();
    }

    List<UUID> failExpired(Instant now) {
        return jdbc.sql("""
                        UPDATE dispatches SET status = 'FAILED'
                        WHERE status = 'PENDING' AND expires_at <= :now
                        RETURNING order_id
                        """)
                .param("now", utc(now))
                .query(UUID.class)
                .list();
    }

    long countPending() {
        return jdbc.sql("SELECT count(*) FROM dispatches WHERE status = 'PENDING'").query(Long.class).single();
    }

    private record DueOrder(UUID orderId, Instant requestedAt) {
    }

    private static Dispatch map(ResultSet rs, int row) throws SQLException {
        Double lat = rs.getObject("pickup_lat", Double.class);
        Double lng = rs.getObject("pickup_lng", Double.class);
        return new Dispatch(
                rs.getObject("order_id", UUID.class),
                Dispatch.Status.valueOf(rs.getString("status")),
                lat == null ? null : new GeoPoint(lat, lng),
                rs.getObject("driver_id", UUID.class),
                rs.getObject("distance_meters", Double.class),
                rs.getInt("attempts"),
                instant(rs, "requested_at"),
                instant(rs, "assigned_at"),
                instant(rs, "picked_up_at"),
                instant(rs, "completed_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
