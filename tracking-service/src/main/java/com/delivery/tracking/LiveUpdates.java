package com.delivery.tracking;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Tells every replica that a delivery changed. The replica that reads an event from Kafka is often not the one that
 * holds the customer's open stream, and Redis pub/sub connects the two.
 */
@Component
class LiveUpdates {

    static final String CHANNEL = "tracking:changed";

    private final StringRedisTemplate redis;

    LiveUpdates(StringRedisTemplate redis) {
        this.redis = redis;
    }

    void announce(UUID orderId) {
        redis.convertAndSend(CHANNEL, orderId.toString());
    }
}
