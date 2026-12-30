package com.delivery.tracking;

import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventType;
import com.delivery.common.event.GeoPoint;
import com.delivery.tracking.TrackingView.TimelineEntry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class DeliveryRepository {

    private final JdbcClient jdbc;

    DeliveryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Delivery(
            UUID orderId, TrackingStatus status, GeoPoint pickup, GeoPoint dropoff, UUID driverId, String driverName) {
    }

    /**
     * Locks the delivery and creates it if needed. The first event to arrive is not always ORDER_CREATED, because
     * events come from more than one topic.
     */
    Delivery findOrCreateForUpdate(UUID orderId) {
        jdbc.sql("INSERT INTO deliveries (order_id, status) VALUES (:id, 'CREATED') ON CONFLICT DO NOTHING")
                .param("id", orderId)
                .update();
        return jdbc.sql("SELECT * FROM deliveries WHERE order_id = :id FOR UPDATE")
                .param("id", orderId)
                .query(DeliveryRepository::map)
                .single();
    }

    Optional<Delivery> find(UUID orderId) {
        return jdbc.sql("SELECT * FROM deliveries WHERE order_id = :id")
                .param("id", orderId)
                .query(DeliveryRepository::map)
                .optional();
    }

    List<UUID> findActiveOrdersOf(UUID driverId) {
        return jdbc.sql("""
                        SELECT order_id FROM deliveries
                        WHERE driver_id = :driverId AND status IN ('ASSIGNED', 'PICKED_UP')
                        """)
                .param("driverId", driverId)
                .query(UUID.class)
                .list();
    }

    void updateStatus(UUID orderId, TrackingStatus status) {
        jdbc.sql("UPDATE deliveries SET status = :status WHERE order_id = :id")
                .param("status", status.name())
                .param("id", orderId)
                .update();
    }

    void updateStops(UUID orderId, GeoPoint pickup, GeoPoint dropoff) {
        jdbc.sql("""
                        UPDATE deliveries
                        SET pickup_lat = :pickupLat, pickup_lng = :pickupLng,
                            dropoff_lat = :dropoffLat, dropoff_lng = :dropoffLng
                        WHERE order_id = :id
                        """)
                .param("pickupLat", pickup.lat())
                .param("pickupLng", pickup.lng())
                .param("dropoffLat", dropoff.lat())
                .param("dropoffLng", dropoff.lng())
                .param("id", orderId)
                .update();
    }

    void updateDriver(UUID orderId, UUID driverId, String driverName) {
        jdbc.sql("UPDATE deliveries SET driver_id = :driverId, driver_name = :driverName WHERE order_id = :id")
                .param("driverId", driverId)
                .param("driverName", driverName)
                .param("id", orderId)
                .update();
    }

    void addTimelineEntry(UUID orderId, EventEnvelope event) {
        jdbc.sql("""
                        INSERT INTO timeline_entries (event_id, order_id, event_type, occurred_at)
                        VALUES (:eventId, :orderId, :type, :occurredAt)
                        """)
                .param("eventId", event.eventId())
                .param("orderId", orderId)
                .param("type", event.eventType().name())
                .param("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    List<TimelineEntry> findTimeline(UUID orderId) {
        return jdbc.sql("""
                        SELECT event_type, occurred_at FROM timeline_entries
                        WHERE order_id = :id ORDER BY occurred_at
                        """)
                .param("id", orderId)
                .query((rs, row) -> new TimelineEntry(
                        EventType.valueOf(rs.getString("event_type")),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private static Delivery map(ResultSet rs, int row) throws SQLException {
        return new Delivery(
                rs.getObject("order_id", UUID.class),
                TrackingStatus.valueOf(rs.getString("status")),
                point(rs, "pickup"),
                point(rs, "dropoff"),
                rs.getObject("driver_id", UUID.class),
                rs.getString("driver_name"));
    }

    private static GeoPoint point(ResultSet rs, String prefix) throws SQLException {
        Double lat = rs.getObject(prefix + "_lat", Double.class);
        Double lng = rs.getObject(prefix + "_lng", Double.class);
        return lat == null ? null : new GeoPoint(lat, lng);
    }
}
