package com.delivery.order;

import com.delivery.common.event.GeoPoint;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class OrderRepository {

    private final JdbcClient jdbc;

    OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false if this customer already used the idempotency key */
    boolean insertIfNew(Order order, String idempotencyKey) {
        return jdbc.sql("""
                        INSERT INTO orders (id, customer_id, package_description,
                                            pickup_address, pickup_lat, pickup_lng,
                                            dropoff_address, dropoff_lat, dropoff_lng,
                                            status, idempotency_key, created_at, updated_at)
                        VALUES (:id, :customerId, :description,
                                :pickupAddress, :pickupLat, :pickupLng,
                                :dropoffAddress, :dropoffLat, :dropoffLng,
                                :status, :key, :createdAt, :createdAt)
                        ON CONFLICT ON CONSTRAINT orders_idempotency DO NOTHING
                        """)
                .param("id", order.id())
                .param("customerId", order.customerId())
                .param("description", order.packageDescription())
                .param("pickupAddress", order.pickup().address())
                .param("pickupLat", order.pickup().location().lat())
                .param("pickupLng", order.pickup().location().lng())
                .param("dropoffAddress", order.dropoff().address())
                .param("dropoffLat", order.dropoff().location().lat())
                .param("dropoffLng", order.dropoff().location().lng())
                .param("status", order.status().name())
                .param("key", idempotencyKey)
                .param("createdAt", utc(order.createdAt()))
                .update() == 1;
    }

    Optional<Order> find(UUID id) {
        return jdbc.sql("SELECT * FROM orders WHERE id = :id")
                .param("id", id)
                .query(OrderRepository::map)
                .optional();
    }

    /** Locks the row, so a cancellation and a delivery event cannot both change the order at once. */
    Optional<Order> findForUpdate(UUID id) {
        return jdbc.sql("SELECT * FROM orders WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(OrderRepository::map)
                .optional();
    }

    Optional<Order> findByIdempotencyKey(String customerId, String idempotencyKey) {
        return jdbc.sql("SELECT * FROM orders WHERE customer_id = :customerId AND idempotency_key = :key")
                .param("customerId", customerId)
                .param("key", idempotencyKey)
                .query(OrderRepository::map)
                .optional();
    }

    List<Order> findByCustomer(String customerId, int limit) {
        return jdbc.sql("SELECT * FROM orders WHERE customer_id = :customerId ORDER BY created_at DESC LIMIT :limit")
                .param("customerId", customerId)
                .param("limit", limit)
                .query(OrderRepository::map)
                .list();
    }

    void updateStatus(UUID id, OrderStatus status, UUID driverId, Instant now) {
        jdbc.sql("""
                        UPDATE orders
                        SET status = :status, driver_id = COALESCE(:driverId, driver_id), updated_at = :now
                        WHERE id = :id
                        """)
                .param("status", status.name())
                .param("driverId", driverId, java.sql.Types.OTHER)
                .param("now", utc(now))
                .param("id", id)
                .update();
    }

    private static Order map(ResultSet rs, int row) throws SQLException {
        return new Order(
                rs.getObject("id", UUID.class),
                rs.getString("customer_id"),
                rs.getString("package_description"),
                new Order.Stop(rs.getString("pickup_address"),
                        new GeoPoint(rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng"))),
                new Order.Stop(rs.getString("dropoff_address"),
                        new GeoPoint(rs.getDouble("dropoff_lat"), rs.getDouble("dropoff_lng"))),
                OrderStatus.valueOf(rs.getString("status")),
                rs.getObject("driver_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
