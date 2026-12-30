package com.delivery.dispatch;

import com.delivery.common.event.GeoPoint;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The drivers who can take an order right now, in a Redis geo index. Finding the nearest ones and reserving one of
 * them needs no database query.
 *
 * <p>The braces in the key names put all keys in the same Redis Cluster slot, which the scripts need.
 */
@Component
class DriverPool {

    private static final String POOL = "{dispatch}:pool";
    private static final String LAST_SEEN = "{dispatch}:last-seen";

    private static final RedisScript<Long> ADD = script("add_driver");
    private static final RedisScript<Long> MOVE = script("move_driver");
    private static final RedisScript<Long> CLAIM = script("claim_driver");
    private static final RedisScript<Long> DROP_CLAIM = script("drop_claim");

    private final StringRedisTemplate redis;

    DriverPool(StringRedisTemplate redis) {
        this.redis = redis;
    }

    record Candidate(UUID driverId, double distanceMeters) {
    }

    /** Nearest first. */
    List<Candidate> nearest(GeoPoint point, double radiusKm, int limit) {
        GeoResults<GeoLocation<String>> results = redis.opsForGeo().search(
                POOL,
                GeoReference.fromCoordinate(new Point(point.lng(), point.lat())),
                new Distance(radiusKm, Metrics.KILOMETERS),
                GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending().limit(limit));
        return results.getContent().stream()
                .map(result -> new Candidate(
                        UUID.fromString(result.getContent().getName()),
                        result.getDistance().getValue() * 1000))
                .toList();
    }

    boolean add(UUID driverId, GeoPoint location, Instant lastSeen) {
        return run(ADD, List.of(POOL, LAST_SEEN, claimKey(driverId)),
                driverId, location.lng(), location.lat(), lastSeen.toEpochMilli());
    }

    void move(UUID driverId, GeoPoint location, Instant lastSeen) {
        run(MOVE, List.of(POOL, LAST_SEEN), driverId, location.lng(), location.lat(), lastSeen.toEpochMilli());
    }

    /** @return false if another order was faster or the driver has not been heard of since {@code seenSince} */
    boolean claim(UUID driverId, UUID orderId, Instant seenSince, Duration lifetime) {
        return run(CLAIM, List.of(POOL, LAST_SEEN, claimKey(driverId)),
                driverId, orderId, seenSince.toEpochMilli(), lifetime.toMillis());
    }

    void dropClaim(UUID driverId, UUID orderId) {
        run(DROP_CLAIM, List.of(claimKey(driverId)), orderId);
    }

    void remove(UUID driverId) {
        redis.opsForZSet().remove(POOL, driverId.toString());
        redis.opsForZSet().remove(LAST_SEEN, driverId.toString());
    }

    Set<UUID> members() {
        Set<String> ids = redis.opsForZSet().range(POOL, 0, -1);
        return ids == null ? Set.of() : ids.stream().map(UUID::fromString).collect(Collectors.toSet());
    }

    private boolean run(RedisScript<Long> script, List<String> keys, Object... arguments) {
        Object[] texts = new String[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            texts[i] = arguments[i].toString();
        }
        return redis.execute(script, keys, texts) == 1L;
    }

    private static String claimKey(UUID driverId) {
        return "{dispatch}:claim:" + driverId;
    }

    private static RedisScript<Long> script(String name) {
        return RedisScript.of(new ClassPathResource("redis/" + name + ".lua"), Long.class);
    }
}
