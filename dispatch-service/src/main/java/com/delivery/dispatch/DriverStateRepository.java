package com.delivery.dispatch;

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

/** Every update carries the time of the event and is dropped if a newer one was applied before. */
@Repository
class DriverStateRepository {

    private static final String FREE_DRIVERS = """
            SELECT s.* FROM driver_states s
            WHERE s.online AND s.located_at >= :seenSince
              AND NOT EXISTS (SELECT 1 FROM dispatches d
                              WHERE d.driver_id = s.driver_id AND d.status IN ('ASSIGNED', 'PICKED_UP'))
            """;

    private final JdbcClient jdbc;

    DriverStateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record DriverState(UUID driverId, String name, GeoPoint location, Instant locatedAt) {
    }

    void online(UUID driverId, String name, GeoPoint location, Instant at) {
        jdbc.sql("""
                        INSERT INTO driver_states (driver_id, name, online, lat, lng, status_changed_at, located_at)
                        VALUES (:id, :name, TRUE, :lat, :lng, :at, :at)
                        ON CONFLICT (driver_id) DO UPDATE
                        SET name = excluded.name, online = TRUE, lat = excluded.lat, lng = excluded.lng,
                            status_changed_at = excluded.status_changed_at, located_at = excluded.located_at
                        WHERE driver_states.status_changed_at < excluded.status_changed_at
                        """)
                .param("id", driverId)
                .param("name", name)
                .param("lat", location.lat())
                .param("lng", location.lng())
                .param("at", utc(at))
                .update();
    }

    void offline(UUID driverId, Instant at) {
        jdbc.sql("""
                        UPDATE driver_states SET online = FALSE, status_changed_at = :at
                        WHERE driver_id = :id AND status_changed_at < :at
                        """)
                .param("id", driverId)
                .param("at", utc(at))
                .update();
    }

    /** @return false if the driver is unknown or a newer position is already stored */
    boolean move(UUID driverId, GeoPoint location, Instant at) {
        return jdbc.sql("""
                        UPDATE driver_states SET lat = :lat, lng = :lng, located_at = :at
                        WHERE driver_id = :id AND located_at < :at
                        """)
                .param("id", driverId)
                .param("lat", location.lat())
                .param("lng", location.lng())
                .param("at", utc(at))
                .update() == 1;
    }

    Optional<DriverState> findOnline(UUID driverId) {
        return jdbc.sql("SELECT * FROM driver_states WHERE driver_id = :id AND online")
                .param("id", driverId)
                .query(DriverStateRepository::map)
                .optional();
    }

    /** The driver, if they can take an order now. */
    Optional<DriverState> findFree(UUID driverId, Instant seenSince) {
        return jdbc.sql(FREE_DRIVERS + " AND s.driver_id = :id")
                .param("id", driverId)
                .param("seenSince", utc(seenSince))
                .query(DriverStateRepository::map)
                .optional();
    }

    List<DriverState> findAllFree(Instant seenSince) {
        return jdbc.sql(FREE_DRIVERS)
                .param("seenSince", utc(seenSince))
                .query(DriverStateRepository::map)
                .list();
    }

    private static DriverState map(ResultSet rs, int row) throws SQLException {
        return new DriverState(
                rs.getObject("driver_id", UUID.class),
                rs.getString("name"),
                new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng")),
                rs.getObject("located_at", OffsetDateTime.class).toInstant());
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
