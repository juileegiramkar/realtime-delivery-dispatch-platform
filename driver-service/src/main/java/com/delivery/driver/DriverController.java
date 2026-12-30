package com.delivery.driver;

import com.delivery.common.event.GeoPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Tag(name = "Drivers")
@RestController
@RequestMapping("/api/drivers")
class DriverController {

    private final DriverService service;

    DriverController(DriverService service) {
        this.service = service;
    }

    record RegisterDriverRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull @Pattern(regexp = "\\+?[0-9]{7,15}", message = "must be 7 to 15 digits") String phone,
            @NotNull Driver.VehicleType vehicleType) {
    }

    record LocationRequest(@NotNull @Valid GeoPoint location) {
    }

    record DriverResponse(
            UUID id,
            String name,
            Driver.VehicleType vehicleType,
            Driver.Availability availability,
            UUID currentOrderId) {
        static DriverResponse of(Driver driver) {
            return new DriverResponse(driver.id(), driver.name(), driver.vehicleType(), driver.availability(),
                    driver.currentOrderId());
        }
    }

    record DriverDetails(DriverResponse driver, GeoPoint location, Instant locationReportedAt) {
    }

    @Operation(summary = "Register a driver")
    @PostMapping
    ResponseEntity<DriverResponse> register(@Valid @RequestBody RegisterDriverRequest request) {
        Driver driver = service.register(request.name(), request.phone(), request.vehicleType());
        return ResponseEntity.created(URI.create("/api/drivers/" + driver.id())).body(DriverResponse.of(driver));
    }

    @Operation(summary = "Get a driver with their last known position")
    @GetMapping("/{id}")
    DriverDetails get(@PathVariable UUID id) {
        DriverResponse driver = DriverResponse.of(service.get(id));
        return service.position(id)
                .map(position -> new DriverDetails(driver, position.location(), position.reportedAt()))
                .orElseGet(() -> new DriverDetails(driver, null, null));
    }

    @Operation(summary = "List drivers", description = "With available=true, only those who can take an order now.")
    @GetMapping
    List<DriverResponse> list(
            @RequestParam(defaultValue = "false") boolean available,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return service.list(available, limit).stream().map(DriverResponse::of).toList();
    }

    @Operation(summary = "Start taking orders")
    @PostMapping("/{id}/online")
    DriverResponse goOnline(@PathVariable UUID id, @Valid @RequestBody LocationRequest request) {
        return DriverResponse.of(service.goOnline(id, request.location()));
    }

    @Operation(summary = "Stop taking orders", description = "A delivery that is under way can still be finished.")
    @PostMapping("/{id}/offline")
    DriverResponse goOffline(@PathVariable UUID id) {
        return DriverResponse.of(service.goOffline(id));
    }

    @Operation(summary = "Report the driver's position")
    @PutMapping("/{id}/location")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void updateLocation(@PathVariable UUID id, @Valid @RequestBody LocationRequest request) {
        service.updateLocation(id, request.location());
    }
}
