package com.delivery.tracking;

import com.delivery.common.event.EventType;
import com.delivery.common.event.GeoPoint;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything a customer sees about one delivery. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrackingView(
        UUID orderId,
        TrackingStatus status,
        DriverView driver,
        Integer etaMinutes,
        List<TimelineEntry> timeline) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DriverView(UUID id, String name, GeoPoint location, Instant locationReportedAt) {
    }

    public record TimelineEntry(EventType event, Instant occurredAt) {
    }
}
