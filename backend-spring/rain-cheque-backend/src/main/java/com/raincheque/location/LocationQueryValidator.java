package com.raincheque.location;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Validates and normalises raw discovery query inputs into {@link NearbyQuery} / {@link BoundsQuery}.
 *
 * <p>Pure and Spring-free; all limits come from {@link LocationProperties}. Every violation is
 * collected and reported together in one {@link InvalidLocationQueryException}.
 *
 * <p>Rules:
 * <ul>
 *   <li>latitude / south / north: required, finite, in [-90, 90].</li>
 *   <li>longitude / west / east: required, finite, in [-180, 180].</li>
 *   <li>radiusMeters: required, finite, &gt; 0 and &lt;= {@code maxRadiusKm * 1000}. Metres, as
 *       requirements FR-4 specifies the nearby search radius in metres.</li>
 *   <li>bounds: south &lt;= north. west &gt; east is allowed and means the box crosses the
 *       antimeridian. Latitude span ({@code north - south}) and longitude span
 *       ({@code east - west}, or {@code (180 - west) + (east + 180)} across the antimeridian) must
 *       each be &lt;= {@code maxBoundsSpanDegrees}. Zero-area boxes are accepted: they are valid
 *       (if degenerate) viewports and the result size is already capped by the limit.</li>
 *   <li>from / to: optional; when both are present, from &lt;= to. No default and no window cap:
 *       requirements do not ask for either, and results are bounded by the limit.</li>
 *   <li>limit: null uses {@code defaultLimit}; &lt; 1 is rejected; above {@code maxLimit} is clamped
 *       to {@code maxLimit} (requirements: "bounded" results with a configurable maximum).</li>
 *   <li>category: trimmed; blank becomes null (no filter); longer than
 *       {@value #MAX_CATEGORY_LENGTH} characters (the projection column size) is rejected.</li>
 * </ul>
 */
public class LocationQueryValidator {

    static final int MAX_CATEGORY_LENGTH = 100;

    private final LocationProperties properties;

    public LocationQueryValidator(LocationProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    public NearbyQuery validateNearby(Double latitude, Double longitude, Double radiusMeters,
                                      Instant from, Instant to, String category, Integer limit) {
        List<InvalidLocationQueryException.Violation> violations = new ArrayList<>();
        checkRange(violations, "latitude", latitude, -90, 90);
        checkRange(violations, "longitude", longitude, -180, 180);
        checkRadius(violations, radiusMeters);
        checkDates(violations, from, to);
        String normalisedCategory = normaliseCategory(violations, category);
        int normalisedLimit = normaliseLimit(violations, limit);
        throwIfAny(violations);
        return new NearbyQuery(latitude, longitude, radiusMeters, from, to, normalisedCategory,
                normalisedLimit);
    }

    public BoundsQuery validateBounds(Double south, Double west, Double north, Double east,
                                      Instant from, Instant to, String category, Integer limit) {
        List<InvalidLocationQueryException.Violation> violations = new ArrayList<>();
        boolean southOk = checkRange(violations, "south", south, -90, 90);
        boolean northOk = checkRange(violations, "north", north, -90, 90);
        boolean westOk = checkRange(violations, "west", west, -180, 180);
        boolean eastOk = checkRange(violations, "east", east, -180, 180);
        double maxSpan = properties.getMaxBoundsSpanDegrees();
        if (southOk && northOk) {
            if (south > north) {
                violations.add(violation("south", "must not be greater than north"));
            } else if (north - south > maxSpan) {
                violations.add(violation("north",
                        "latitude span (north - south) must not exceed " + maxSpan + " degrees"));
            }
        }
        if (westOk && eastOk && longitudeSpan(west, east) > maxSpan) {
            violations.add(violation("east",
                    "longitude span (west to east) must not exceed " + maxSpan + " degrees"));
        }
        checkDates(violations, from, to);
        String normalisedCategory = normaliseCategory(violations, category);
        int normalisedLimit = normaliseLimit(violations, limit);
        throwIfAny(violations);
        return new BoundsQuery(south, west, north, east, from, to, normalisedCategory,
                normalisedLimit);
    }

    /** Eastward distance in degrees from west to east; wraps when the box crosses the antimeridian. */
    static double longitudeSpan(double west, double east) {
        return east >= west ? east - west : (180 - west) + (east + 180);
    }

    private static boolean checkRange(List<InvalidLocationQueryException.Violation> violations,
                                      String field, Double value, double min, double max) {
        if (value == null) {
            violations.add(violation(field, "is required"));
            return false;
        }
        if (!Double.isFinite(value) || value < min || value > max) {
            violations.add(violation(field, "must be a number between " + fmt(min) + " and " + fmt(max)));
            return false;
        }
        return true;
    }

    private void checkRadius(List<InvalidLocationQueryException.Violation> violations, Double radiusMeters) {
        double maxMeters = properties.getMaxRadiusKm() * 1000.0;
        if (radiusMeters == null) {
            violations.add(violation("radiusMeters", "is required"));
        } else if (!Double.isFinite(radiusMeters) || radiusMeters <= 0 || radiusMeters > maxMeters) {
            violations.add(violation("radiusMeters",
                    "must be greater than 0 and at most " + fmt(maxMeters) + " metres"));
        }
    }

    private static void checkDates(List<InvalidLocationQueryException.Violation> violations,
                                   Instant from, Instant to) {
        if (from != null && to != null && from.isAfter(to)) {
            violations.add(violation("from", "must not be after to"));
        }
    }

    private static String normaliseCategory(List<InvalidLocationQueryException.Violation> violations,
                                            String category) {
        if (category == null) {
            return null;
        }
        String trimmed = category.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_CATEGORY_LENGTH) {
            violations.add(violation("category",
                    "must be at most " + MAX_CATEGORY_LENGTH + " characters"));
            return null;
        }
        return trimmed;
    }

    private int normaliseLimit(List<InvalidLocationQueryException.Violation> violations, Integer limit) {
        if (limit == null) {
            return properties.getDefaultLimit();
        }
        if (limit < 1) {
            violations.add(violation("limit", "must be at least 1"));
            return properties.getDefaultLimit();
        }
        return Math.min(limit, properties.getMaxLimit());
    }

    private static void throwIfAny(List<InvalidLocationQueryException.Violation> violations) {
        if (!violations.isEmpty()) {
            throw new InvalidLocationQueryException(violations);
        }
    }

    private static InvalidLocationQueryException.Violation violation(String field, String reason) {
        return new InvalidLocationQueryException.Violation(field, reason);
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
}
