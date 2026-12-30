package com.delivery.common.event;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/**
 * A position in decimal degrees. Latitude stops at 85.05 because that is the range Redis GEO commands accept.
 */
public record GeoPoint(
        @NotNull @DecimalMin("-85.05") @DecimalMax("85.05") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
}
