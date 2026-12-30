package com.delivery.tracking;

import com.delivery.common.event.GeoPoint;
import com.delivery.common.geo.GeoMath;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * A rough estimate: straight-line distance, stretched by a detour factor, at an average speed. It knows nothing
 * about roads or traffic. A routing service would replace this class.
 */
@Component
class EtaEstimator {

    @ConfigurationProperties("tracking")
    record EtaProperties(double averageSpeedKmh, double detourFactor) {
    }

    private final EtaProperties properties;

    EtaEstimator(EtaProperties properties) {
        this.properties = properties;
    }

    /** @return whole minutes until the delivery arrives, or null if that is not known */
    Integer estimateMinutes(TrackingStatus status, GeoPoint driver, GeoPoint pickup, GeoPoint dropoff) {
        if (!status.isActive() || driver == null || pickup == null || dropoff == null) {
            return null;
        }
        double meters = status == TrackingStatus.ASSIGNED
                ? GeoMath.distanceMeters(driver, pickup) + GeoMath.distanceMeters(pickup, dropoff)
                : GeoMath.distanceMeters(driver, dropoff);
        double metersPerMinute = properties.averageSpeedKmh() * 1000 / 60;
        return (int) Math.ceil(meters * properties.detourFactor() / metersPerMinute);
    }
}
