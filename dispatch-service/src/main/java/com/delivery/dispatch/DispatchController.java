package com.delivery.dispatch;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Dispatch")
@RestController
@RequestMapping("/api/dispatches")
class DispatchController {

    private final Deliveries deliveries;

    DispatchController(Deliveries deliveries) {
        this.deliveries = deliveries;
    }

    record DriverRequest(@NotNull UUID driverId) {
    }

    @Operation(summary = "See which driver has an order, and since when")
    @GetMapping("/{orderId}")
    Dispatch get(@PathVariable UUID orderId) {
        return deliveries.get(orderId);
    }

    @Operation(summary = "The driver has picked the order up")
    @PostMapping("/{orderId}/pickup")
    Dispatch pickUp(@PathVariable UUID orderId, @Valid @RequestBody DriverRequest request) {
        return deliveries.pickUp(orderId, request.driverId());
    }

    @Operation(summary = "The driver has delivered the order")
    @PostMapping("/{orderId}/complete")
    Dispatch complete(@PathVariable UUID orderId, @Valid @RequestBody DriverRequest request) {
        return deliveries.complete(orderId, request.driverId());
    }
}
