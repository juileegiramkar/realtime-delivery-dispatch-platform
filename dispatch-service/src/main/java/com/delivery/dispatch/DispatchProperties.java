package com.delivery.dispatch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param searchRadiusKm   how far from the pickup point a driver may be
 * @param maxCandidates    how many of the nearest drivers one search returns
 * @param giveUpAfter      how long an order waits for a driver before it fails
 * @param driverStaleAfter a driver who has not reported a position for this long gets no new orders
 * @param claimLifetime    how long a driver stays reserved if the process stops in the middle of an assignment
 * @param firstRetryDelay  the pause after the first unsuccessful search; it doubles each time
 * @param maxRetryDelay    the longest pause between two searches
 */
@ConfigurationProperties("dispatch")
public record DispatchProperties(
        @DefaultValue("10") double searchRadiusKm,
        @DefaultValue("10") int maxCandidates,
        @DefaultValue("10m") Duration giveUpAfter,
        @DefaultValue("10m") Duration driverStaleAfter,
        @DefaultValue("30s") Duration claimLifetime,
        @DefaultValue("2s") Duration firstRetryDelay,
        @DefaultValue("30s") Duration maxRetryDelay) {
}
