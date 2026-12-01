package com.raincheque.location;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LocationQueryValidatorTest {

    private static final Instant T1 = Instant.parse("2026-06-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-06-02T10:00:00Z");

    private final LocationQueryValidator validator = new LocationQueryValidator(new LocationProperties());

    private static List<String> fields(Runnable call) {
        try {
            call.run();
        } catch (InvalidLocationQueryException e) {
            return e.getViolations().stream().map(InvalidLocationQueryException.Violation::field).toList();
        }
        throw new AssertionError("expected InvalidLocationQueryException");
    }

    // ---- nearby: coordinates ----

    @Test
    void acceptsExactCoordinateBoundaries() {
        assertThat(validator.validateNearby(-90.0, -180.0, 1000.0, null, null, null, null).latitude())
                .isEqualTo(-90.0);
        assertThat(validator.validateNearby(90.0, 180.0, 1000.0, null, null, null, null).longitude())
                .isEqualTo(180.0);
    }

    @Test
    void rejectsCoordinatesJustOutOfRange() {
        assertThat(fields(() -> validator.validateNearby(90.000001, -180.000001, 1000.0, null, null, null, null)))
                .containsExactly("latitude", "longitude");
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsNonFiniteNumbers(double bad) {
        assertThat(fields(() -> validator.validateNearby(bad, bad, bad, null, null, null, null)))
                .containsExactly("latitude", "longitude", "radiusMeters");
    }

    @Test
    void rejectsNullsAndNamesEachField() {
        assertThatThrownBy(() -> validator.validateNearby(null, null, null, null, null, null, null))
                .isInstanceOf(InvalidLocationQueryException.class)
                .hasMessageContaining("latitude is required")
                .hasMessageContaining("longitude is required")
                .hasMessageContaining("radiusMeters is required");
    }

    // ---- nearby: radius ----

    @Test
    void acceptsRadiusEqualToMaximum() {
        assertThat(validator.validateNearby(0.0, 0.0, 50_000.0, null, null, null, null).radiusMeters())
                .isEqualTo(50_000.0);
    }

    @Test
    void rejectsRadiusAboveMaximumZeroAndNegative() {
        assertThat(fields(() -> validator.validateNearby(0.0, 0.0, 50_000.0001, null, null, null, null)))
                .containsExactly("radiusMeters");
        assertThat(fields(() -> validator.validateNearby(0.0, 0.0, 0.0, null, null, null, null)))
                .containsExactly("radiusMeters");
        assertThat(fields(() -> validator.validateNearby(0.0, 0.0, -1.0, null, null, null, null)))
                .containsExactly("radiusMeters");
    }

    // ---- dates ----

    @Test
    void datesAreOptionalAndEqualFromToIsAccepted() {
        NearbyQuery q = validator.validateNearby(0.0, 0.0, 10.0, T1, T1, null, null);
        assertThat(q.from()).isEqualTo(T1);
        assertThat(q.to()).isEqualTo(T1);
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, T1, null, null, null).to()).isNull();
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, T2, null, null).from()).isNull();
    }

    @Test
    void rejectsFromAfterTo() {
        assertThat(fields(() -> validator.validateNearby(0.0, 0.0, 10.0, T2, T1, null, null)))
                .containsExactly("from");
        assertThat(fields(() -> validator.validateBounds(0.0, 0.0, 1.0, 1.0, T2, T1, null, null)))
                .containsExactly("from");
    }

    // ---- limit ----

    @Test
    void nullLimitUsesDefaultAndOverMaxIsClamped() {
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, null, null).limit()).isEqualTo(100);
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, null, 200).limit()).isEqualTo(200);
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, null, 201).limit()).isEqualTo(200);
        assertThat(validator.validateBounds(0.0, 0.0, 1.0, 1.0, null, null, null, 10_000).limit()).isEqualTo(200);
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, null, 1).limit()).isEqualTo(1);
    }

    @Test
    void rejectsZeroAndNegativeLimit() {
        assertThat(fields(() -> validator.validateNearby(0.0, 0.0, 10.0, null, null, null, 0)))
                .containsExactly("limit");
        assertThat(fields(() -> validator.validateBounds(0.0, 0.0, 1.0, 1.0, null, null, null, -5)))
                .containsExactly("limit");
    }

    // ---- category ----

    @Test
    void categoryIsTrimmedAndBlankBecomesNull() {
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, "  Music ", null).category())
                .isEqualTo("Music");
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, "   ", null).category()).isNull();
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, "", null).category()).isNull();
    }

    @Test
    void rejectsOverlongCategory() {
        String ok = "a".repeat(100);
        assertThat(validator.validateNearby(0.0, 0.0, 10.0, null, null, ok, null).category()).isEqualTo(ok);
        assertThat(fields(() -> validator.validateNearby(0.0, 0.0, 10.0, null, null, "a".repeat(101), null)))
                .containsExactly("category");
    }

    // ---- bounds ----

    @Test
    void acceptsValidBoundsAndZeroAreaBox() {
        BoundsQuery q = validator.validateBounds(-26.3, 27.9, -26.0, 28.2, null, null, null, null);
        assertThat(q.south()).isEqualTo(-26.3);
        assertThat(q.east()).isEqualTo(28.2);
        assertThat(q.limit()).isEqualTo(100);
        assertThat(validator.validateBounds(10.0, 20.0, 10.0, 20.0, null, null, null, null)).isNotNull();
    }

    @Test
    void rejectsMissingAndOutOfRangeCorners() {
        assertThat(fields(() -> validator.validateBounds(null, null, null, null, null, null, null, null)))
                .containsExactlyInAnyOrder("south", "west", "north", "east");
        assertThat(fields(() -> validator.validateBounds(-90.5, -181.0, 91.0, 180.5, null, null, null, null)))
                .containsExactlyInAnyOrder("south", "west", "north", "east");
    }

    @Test
    void rejectsSouthAboveNorth() {
        assertThat(fields(() -> validator.validateBounds(2.0, 0.0, 1.0, 1.0, null, null, null, null)))
                .containsExactly("south");
    }

    @Test
    void latitudeSpanLimitIsInclusive() {
        assertThat(validator.validateBounds(0.0, 0.0, 5.0, 1.0, null, null, null, null)).isNotNull();
        assertThat(fields(() -> validator.validateBounds(0.0, 0.0, 5.001, 1.0, null, null, null, null)))
                .containsExactly("north");
    }

    @Test
    void longitudeSpanLimitIsInclusive() {
        assertThat(validator.validateBounds(0.0, 10.0, 1.0, 15.0, null, null, null, null)).isNotNull();
        assertThat(fields(() -> validator.validateBounds(0.0, 10.0, 1.0, 15.001, null, null, null, null)))
                .containsExactly("east");
    }

    @Test
    void antimeridianBoxUnderLimitIsAccepted() {
        // 178 -> 180 -> -178 is 4 degrees wide.
        BoundsQuery q = validator.validateBounds(0.0, 178.0, 1.0, -178.0, null, null, null, null);
        assertThat(q.crossesAntimeridian()).isTrue();
        assertThat(LocationQueryValidator.longitudeSpan(178.0, -178.0)).isEqualTo(4.0);
    }

    @Test
    void antimeridianBoxOverLimitIsRejected() {
        // 170 -> 180 -> -170 is 20 degrees wide, even though |east - west| looks like 340.
        assertThat(fields(() -> validator.validateBounds(0.0, 170.0, 1.0, -170.0, null, null, null, null)))
                .containsExactly("east");
        // Wrapping almost all the way around is far over the limit.
        assertThat(fields(() -> validator.validateBounds(0.0, 1.0, 1.0, -1.0, null, null, null, null)))
                .containsExactly("east");
    }

    @Test
    void collectsAllViolationsAtOnce() {
        assertThat(fields(() -> validator.validateBounds(0.0, 0.0, 10.0, 10.0, T2, T1, "x".repeat(101), 0)))
                .containsExactly("north", "east", "from", "category", "limit");
    }

    @Test
    void usesConfiguredLimits() {
        LocationProperties p = new LocationProperties();
        p.setMaxRadiusKm(1);
        p.setDefaultLimit(5);
        p.setMaxLimit(10);
        p.setMaxBoundsSpanDegrees(0.5);
        LocationQueryValidator custom = new LocationQueryValidator(p);
        assertThat(custom.validateNearby(0.0, 0.0, 1000.0, null, null, null, null).limit()).isEqualTo(5);
        assertThat(custom.validateNearby(0.0, 0.0, 1000.0, null, null, null, 50).limit()).isEqualTo(10);
        assertThat(fields(() -> custom.validateNearby(0.0, 0.0, 1000.1, null, null, null, null)))
                .containsExactly("radiusMeters");
        assertThat(fields(() -> custom.validateBounds(0.0, 0.0, 0.6, 0.1, null, null, null, null)))
                .containsExactly("north");
    }
}
