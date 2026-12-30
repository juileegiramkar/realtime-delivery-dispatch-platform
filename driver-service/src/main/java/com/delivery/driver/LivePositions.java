package com.delivery.driver;

import com.delivery.common.event.GeoPoint;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The last known position of every online driver, kept in Redis only. Positions change every few seconds and are
 * worthless soon after, so they are not worth a database write. An entry disappears when a driver stops reporting.
 */
@Component
class LivePositions {

    private static final Duration TIME_TO_LIVE = Duration.ofMinutes(30);

    private final StringRedisTemplate redis;

    LivePositions(StringRedisTemplate redis) {
        this.redis = redis;
    }

    record Position(GeoPoint location, Instant reportedAt) {
    }

    void save(UUID driverId, GeoPoint location, Instant now) {
        redis.opsForHash().putAll(key(driverId), Map.of(
                "lat", location.lat().toString(),
                "lng", location.lng().toString(),
                "at", now.toString()));
        redis.expire(key(driverId), TIME_TO_LIVE);
    }

    Optional<Position> find(UUID driverId) {
        List<Object> values = redis.opsForHash().multiGet(key(driverId), List.of("lat", "lng", "at"));
        if (values.contains(null)) {
            return Optional.empty();
        }
        GeoPoint location = new GeoPoint(
                Double.valueOf((String) values.get(0)), Double.valueOf((String) values.get(1)));
        return Optional.of(new Position(location, Instant.parse((String) values.get(2))));
    }

    boolean contains(UUID driverId) {
        return redis.hasKey(key(driverId));
    }

    void remove(UUID driverId) {
        redis.delete(key(driverId));
    }

    private static String key(UUID driverId) {
        return "driver:position:" + driverId;
    }
}
