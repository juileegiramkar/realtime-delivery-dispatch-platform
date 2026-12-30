package com.delivery.driver;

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
class DriverRepository {

    private final JdbcClient jdbc;

    DriverRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false if the phone number is already registered */
    boolean insertIfNew(Driver driver) {
        return jdbc.sql("""
                        INSERT INTO drivers (id, name, phone, vehicle_type, created_at, updated_at)
                        VALUES (:id, :name, :phone, :vehicleType, :createdAt, :createdAt)
                        ON CONFLICT (phone) DO NOTHING
                        """)
                .param("id", driver.id())
                .param("name", driver.name())
                .param("phone", driver.phone())
                .param("vehicleType", driver.vehicleType().name())
                .param("createdAt", utc(driver.createdAt()))
                .update() == 1;
    }

    Optional<Driver> find(UUID id) {
        return jdbc.sql("SELECT * FROM drivers WHERE id = :id")
                .param("id", id)
                .query(DriverRepository::map)
                .optional();
    }

    List<Driver> findAll(int limit) {
        return jdbc.sql("SELECT * FROM drivers ORDER BY created_at DESC LIMIT :limit")
                .param("limit", limit)
                .query(DriverRepository::map)
                .list();
    }

    List<Driver> findAvailable(int limit) {
        return jdbc.sql("""
                        SELECT * FROM drivers
                        WHERE online AND current_order_id IS NULL
                        ORDER BY updated_at
                        LIMIT :limit
                        """)
                .param("limit", limit)
                .query(DriverRepository::map)
                .list();
    }

    Optional<Driver> setOnline(UUID id, boolean online, Instant now) {
        return jdbc.sql("UPDATE drivers SET online = :online, updated_at = :now WHERE id = :id RETURNING *")
                .param("online", online)
                .param("now", utc(now))
                .param("id", id)
                .query(DriverRepository::map)
                .optional();
    }

    void setCurrentOrder(UUID driverId, UUID orderId, Instant now) {
        jdbc.sql("UPDATE drivers SET current_order_id = :orderId, updated_at = :now WHERE id = :id")
                .param("orderId", orderId)
                .param("now", utc(now))
                .param("id", driverId)
                .update();
    }

    /**
     * Frees the driver only from this order. The driver may have the next order already, because events about two
     * orders are not ordered relative to each other.
     */
    void clearCurrentOrder(UUID driverId, UUID orderId, Instant now) {
        jdbc.sql("""
                        UPDATE drivers SET current_order_id = NULL, updated_at = :now
                        WHERE id = :id AND current_order_id = :orderId
                        """)
                .param("orderId", orderId)
                .param("now", utc(now))
                .param("id", driverId)
                .update();
    }

    private static Driver map(ResultSet rs, int row) throws SQLException {
        return new Driver(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("phone"),
                Driver.VehicleType.valueOf(rs.getString("vehicle_type")),
                rs.getBoolean("online"),
                rs.getObject("current_order_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
