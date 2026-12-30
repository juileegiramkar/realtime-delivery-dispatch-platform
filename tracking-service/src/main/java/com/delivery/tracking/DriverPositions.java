package com.delivery.tracking;

import com.delivery.common.event.GeoPoint;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The latest position of each driver. It lives in Redis only, because the next one replaces it within seconds. */
@Component
class DriverPositions {

    private static final Duration TIME_TO_LIVE = Duration.ofMinutes(30);

    private final StringRedisTemplate redis;

    DriverPositions(StringRedisTemplate redis) {
        this.redis = redis;
    }

    record Position(GeoPoint location, Instant reportedAt) {
    }

    void save(UUID driverId, GeoPoint location, Instant reportedAt) {
        redis.opsForHash().putAll(key(driverId), Map.of(
                "lat", location.lat().toString(),
                "lng", location.lng().toString(),
                "at", reportedAt.toString()));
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

    private static String key(UUID driverId) {
        return "tracking:driver:" + driverId;
    }
}
