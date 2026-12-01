package com.raincheque.location;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;

/**
 * Property tests for {@link LocationQueryValidator}.
 *
 * <p><b>Validates: Requirements FR-4, FR-5, NFR (bounded result limit)</b>
 */
class LocationQueryValidatorPropertyTest {

    private final LocationQueryValidator validator = new LocationQueryValidator(new LocationProperties());

    /** Any in-range latitude, longitude and radius is accepted and passed through unchanged. */
    @Property(tries = 200)
    void inRangeNearbyInputsAreAccepted(
            @ForAll @DoubleRange(min = -90, max = 90) double lat,
            @ForAll @DoubleRange(min = -180, max = 180) double lng,
            @ForAll @DoubleRange(min = 0.01, max = 50_000) double radiusMeters,
            @ForAll @IntRange(min = 1, max = 10_000) int limit) {
        NearbyQuery q = validator.validateNearby(lat, lng, radiusMeters, null, null, null, limit);
        assertThat(q.latitude()).isEqualTo(lat);
        assertThat(q.longitude()).isEqualTo(lng);
        assertThat(q.radiusMeters()).isEqualTo(radiusMeters);
        assertThat(q.limit()).isEqualTo(Math.min(limit, 200));
    }

    /** A bounds box is accepted exactly when its antimeridian-aware longitude span is within the limit. */
    @Property(tries = 200)
    void longitudeSpanDecidesAcceptance(
            @ForAll @DoubleRange(min = -180, max = 180) double west,
            @ForAll @DoubleRange(min = -180, max = 180) double east) {
        double span = east >= west ? east - west : (180 - west) + (east + 180);
        boolean accepted;
        try {
            validator.validateBounds(0.0, west, 1.0, east, null, null, null, null);
            accepted = true;
        } catch (InvalidLocationQueryException e) {
            accepted = false;
        }
        assertThat(accepted).isEqualTo(span <= 5.0);
    }
}
