package com.delivery.common.geo;

import com.delivery.common.event.GeoPoint;

public final class GeoMath {

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private GeoMath() {
    }

    /** Straight-line (great-circle) distance. */
    public static double distanceMeters(GeoPoint a, GeoPoint b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat())) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
