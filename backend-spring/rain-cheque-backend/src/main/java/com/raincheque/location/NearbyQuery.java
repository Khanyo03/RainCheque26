package com.raincheque.location;

import java.time.Instant;

/**
 * Parameters for a radius search over the {@code event_location} projection.
 *
 * <p>{@code from}, {@code to} and {@code category} are optional (null means "no filter"). An event
 * matches the date window if it overlaps it: it has not ended before {@code from} (end time, or start
 * time when there is no end time) and it starts no later than {@code to}. {@code category} is an exact,
 * case-sensitive match, consistent with the existing category filters on the Event API.
 *
 * <p>The constructor only rejects values that would make the SQL meaningless (non-finite numbers,
 * negative radius, non-positive limit). Range checks against {@link LocationProperties} (coordinate
 * bounds, maximum radius, maximum limit, date order) belong to the request validation layer.
 */
public record NearbyQuery(
        double latitude,
        double longitude,
        double radiusMeters,
        Instant from,
        Instant to,
        String category,
        int limit) {

    public NearbyQuery {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) {
            throw new IllegalArgumentException("latitude and longitude must be finite numbers");
        }
        if (!Double.isFinite(radiusMeters) || radiusMeters < 0) {
            throw new IllegalArgumentException("radiusMeters must be a finite, non-negative number");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be greater than 0");
        }
    }
}
