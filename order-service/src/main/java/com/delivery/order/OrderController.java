package com.delivery.order;

import com.delivery.common.event.GeoPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@Tag(name = "Orders")
@RestController
@RequestMapping("/api/orders")
class OrderController {

    private final OrderService service;

    OrderController(OrderService service) {
        this.service = service;
    }

    record CreateOrderRequest(
            @NotBlank @Size(max = 100) String customerId,
            @NotBlank @Size(max = 500) String packageDescription,
            @NotNull @Valid StopRequest pickup,
            @NotNull @Valid StopRequest dropoff) {
    }

    record StopRequest(@NotBlank @Size(max = 300) String address, @NotNull @Valid GeoPoint location) {
        Order.Stop toStop() {
            return new Order.Stop(address, location);
        }
    }

    record CancelOrderRequest(@NotBlank @Size(max = 300) String reason) {
    }

    @Operation(summary = "Create an order",
            description = "Returns 201 for a new order, and 200 with the first order if the Idempotency-Key was used before.")
    @PostMapping
    ResponseEntity<Order> create(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        OrderService.Placement placement = service.place(
                idempotencyKey,
                request.customerId(),
                request.packageDescription(),
                request.pickup().toStop(),
                request.dropoff().toStop());
        if (!placement.created()) {
            return ResponseEntity.ok(placement.order());
        }
        return ResponseEntity.created(URI.create("/api/orders/" + placement.order().id())).body(placement.order());
    }

    @Operation(summary = "Get one order")
    @GetMapping("/{id}")
    Order get(@PathVariable UUID id) {
        return service.get(id);
    }

    @Operation(summary = "List a customer's orders, newest first")
    @GetMapping
    List<Order> list(
            @RequestParam @NotBlank String customerId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return service.listForCustomer(customerId, limit);
    }

    @Operation(summary = "Cancel an order", description = "Possible until the driver has picked the order up.")
    @PostMapping("/{id}/cancel")
    Order cancel(@PathVariable UUID id, @Valid @RequestBody CancelOrderRequest request) {
        return service.cancel(id, request.reason());
    }
}
