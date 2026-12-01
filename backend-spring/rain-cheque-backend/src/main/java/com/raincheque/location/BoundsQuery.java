package com.raincheque.location;

import java.time.Instant;

/**
 * Parameters for a map-viewport search over the {@code event_location} projection.
 *
 * <p>{@code south}/{@code west} are the south-west corner and {@code north}/{@code east} the north-east
 * corner, matching Google Maps {@code LatLngBounds.getSouthWest()} / {@code getNorthEast()}. A viewport
 * that crosses the antimeridian has {@code west > east} (for example west=170, east=-170); that is valid
 * and is reported by {@link #crossesAntimeridian()}.
 *
 * <p>{@code from}, {@code to} and {@code category} are optional and behave exactly as in
 * {@link NearbyQuery}: overlap-based date window, exact case-sensitive category.
 *
 * <p>The constructor only rejects values that would make the SQL meaningless (non-finite numbers,
 * south above north, non-positive limit). Range checks against {@link LocationProperties} (coordinate
 * ranges, maximum span, maximum limit, date order) belong to the request validation layer.
 */
public record BoundsQuery(
        double south,
        double west,
        double north,
        double east,
        Instant from,
        Instant to,
        String category,
        int limit) {

    public BoundsQuery {
        if (!Double.isFinite(south) || !Double.isFinite(west)
                || !Double.isFinite(north) || !Double.isFinite(east)) {
            throw new IllegalArgumentException("bounds must be finite numbers");
        }
        if (south > north) {
            throw new IllegalArgumentException("south must not be greater than north");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be greater than 0");
        }
    }

    /** True when the viewport wraps across longitude 180/-180, i.e. {@code west > east}. */
    public boolean crossesAntimeridian() {
        return west > east;
    }
}
