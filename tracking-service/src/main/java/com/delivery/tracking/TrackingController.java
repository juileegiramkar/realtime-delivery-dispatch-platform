package com.delivery.tracking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@Tag(name = "Tracking")
@RestController
@RequestMapping("/api/tracking")
class TrackingController {

    private final TrackingQueries queries;
    private final LiveStreams streams;

    TrackingController(TrackingQueries queries, LiveStreams streams) {
        this.queries = queries;
        this.streams = streams;
    }

    @Operation(summary = "Where a delivery is now")
    @GetMapping("/{orderId}")
    TrackingView get(@PathVariable UUID orderId) {
        return queries.get(orderId);
    }

    @Operation(summary = "Follow a delivery live",
            description = "Server-sent events: the current state first, then one event per change, until the delivery ends.")
    @GetMapping(path = "/{orderId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@PathVariable UUID orderId) {
        return streams.open(orderId);
    }
}
