package com.raincheque.location;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Runs JdbcEventLocationRepository against real PostgreSQL 17 + PostGIS 3.5 with the Flyway migrations.
 * Covers what the SQL-shape unit tests cannot: all Flyway migrations on a fresh database, the version guard,
 * PostGIS distance/envelope behaviour, and binding null Timestamp/VARCHAR parameters into the casts.
 *
 * <p>Skipped when Docker is not available. Each test runs in a rolled-back transaction (@JdbcTest).
 */
@Testcontainers(disabledWithoutDocker = true)
@JdbcTest(properties = {
        "raincheque.location.enabled=true",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration/postgresql,classpath:db/seed/postgresql",
        "spring.flyway.baseline-on-migrate=false",
        "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = JdbcEventLocationRepositoryContainerTest.Config.class)
class JdbcEventLocationRepositoryContainerTest {

    /** Explicit configuration so the slice does not pick up the main class (@EnableJpaAuditing needs JPA). */
    @Configuration
    @Import(JdbcEventLocationRepository.class)
    static class Config {
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = LocationTestContainers.postgis();

    // Cape Town city centre, used as the search origin.
    private static final double CT_LAT = -33.9249;
    private static final double CT_LNG = 18.4241;

    private static final Instant MAY_1_18H = Instant.parse("2030-05-01T18:00:00Z");
    private static final Instant MAY_1_21H = Instant.parse("2030-05-01T21:00:00Z");
    private static final Instant JUN_1 = Instant.parse("2030-06-01T10:00:00Z");
    private static final Instant JUL_1 = Instant.parse("2030-07-01T10:00:00Z");
    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");

    @Autowired private JdbcEventLocationRepository repository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void fixture() {
        // Nearby fixture around Cape Town.
        upsert(1, 1, "Music", "PUBLISHED", MAY_1_18H, MAY_1_21H, CT_LAT, CT_LNG);
        upsert(2, 1, "Sport", "PUBLISHED", JUN_1, null, -33.9349, 18.4241);    // ~1.11 km south
        upsert(3, 1, "Music", "PUBLISHED", JUL_1, null, -33.9321, 18.8602);    // Stellenbosch, ~40 km
        upsert(4, 1, "Music", "PUBLISHED", JUN_1, null, -26.2041, 28.0473);    // Johannesburg, ~1,260 km
        upsert(5, 2, "Music", "CANCELLED", MAY_1_18H, null, CT_LAT, CT_LNG);  // same point, cancelled
        upsert(6, 1, "Music", "PUBLISHED", MAY_1_18H, null, null, null);       // no location
        // Pacific fixture for the antimeridian.
        upsert(20, 1, "Music", "PUBLISHED", JUN_1, null, -18.1416, 178.4419);  // Suva, Fiji
        upsert(21, 1, "Music", "PUBLISHED", JUL_1, null, -13.8333, -171.7667); // Apia, Samoa
        upsert(22, 1, "Music", "PUBLISHED", JUN_1, null, -21.2367, -159.7777); // Rarotonga, outside east edge
    }

    // ---------------------------------------------------------------- Flyway

    @Test
    void flywayAppliesAllMigrationsOnFreshPostgis() throws Exception {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);
        // Every V<n>__*.sql on the classpath, in version order, so a new migration does not break this test.
        List<String> expected = java.util.Arrays.stream(
                        new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                                .getResources("classpath*:db/*/postgresql/V*__*.sql"))
                .map(r -> r.getFilename().substring(1, r.getFilename().indexOf("__")))
                .distinct()
                .sorted(java.util.Comparator.comparing(java.math.BigInteger::new))
                .toList();
        assertThat(expected).contains("1", "2", "3", "4", "5");
        assertThat(versions).containsExactlyElementsOf(expected);

        // V5: event_outbox.correlation_id VARCHAR(64), nullable (must match OutboxEvent for ddl-auto=validate).
        Map<String, Object> column = jdbcTemplate.queryForMap(
                "SELECT data_type, character_maximum_length, is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'event_outbox' AND column_name = 'correlation_id'");
        assertThat(column.get("data_type")).isEqualTo("character varying");
        assertThat(((Number) column.get("character_maximum_length")).intValue()).isEqualTo(64);
        assertThat(column.get("is_nullable")).isEqualTo("YES");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_extension WHERE extname = 'postgis'", Integer.class)).isEqualTo(1);
        List<String> indexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE tablename = 'event_location'", String.class);
        assertThat(indexes).contains("idx_event_location_geo", "idx_event_location_geom",
                "idx_event_location_status_start");
    }

    // ---------------------------------------------------------------- versioned upsert

    @Test
    void upsertAppliesOnlyStrictlyHigherVersions() {
        assertThat(upsert(100, 2, "Music", "PUBLISHED", JUN_1, null, CT_LAT, CT_LNG, "v2")).isEqualTo(1);
        assertThat(upsert(100, 1, "Music", "PUBLISHED", JUN_1, null, CT_LAT, CT_LNG, "v1")).isZero();
        assertThat(upsert(100, 2, "Music", "PUBLISHED", JUN_1, null, CT_LAT, CT_LNG, "v2-dup")).isZero();
        assertThat(repository.findById(100).orElseThrow().title()).isEqualTo("v2");

        assertThat(upsert(100, 3, "Sport", "PUBLISHED", JUL_1, null, -33.0, 18.0, "v3")).isEqualTo(1);
        EventLocation v3 = repository.findById(100).orElseThrow();
        assertThat(v3.eventVersion()).isEqualTo(3);
        assertThat(v3.title()).isEqualTo("v3");
        assertThat(v3.category()).isEqualTo("Sport");
        assertThat(v3.startTimeUtc()).isEqualTo(JUL_1);
        assertThat(v3.latitude()).isEqualTo(-33.0);
        assertThat(v3.longitude()).isEqualTo(18.0);
    }

    @Test
    void cancelMarkerRejectsOlderUpdate() {
        upsert(101, 1, "Music", "PUBLISHED", JUN_1, null, CT_LAT, CT_LNG, "published");
        assertThat(upsert(101, 3, "Music", "CANCELLED", JUN_1, null, CT_LAT, CT_LNG, "cancelled")).isEqualTo(1);

        assertThat(upsert(101, 2, "Music", "PUBLISHED", JUN_1, null, CT_LAT, CT_LNG, "late update")).isZero();

        EventLocation stored = repository.findById(101).orElseThrow();
        assertThat(stored.status()).isEqualTo("CANCELLED");
        assertThat(stored.eventVersion()).isEqualTo(3);
        assertThat(searchNearby(CT_LAT, CT_LNG, 1000, null, null, null, 100)).doesNotContain(101L);
    }

    @Test
    void upsertStoresNullLocationAndRoundTripsTimestamps() {
        upsert(102, 1, null, "PUBLISHED", MAY_1_18H, MAY_1_21H, null, null, "no location");

        EventLocation stored = repository.findById(102).orElseThrow();
        assertThat(stored.latitude()).isNull();
        assertThat(stored.longitude()).isNull();
        assertThat(stored.category()).isNull();
        assertThat(stored.startTimeUtc()).isEqualTo(MAY_1_18H);
        assertThat(stored.endTimeUtc()).isEqualTo(MAY_1_21H);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT location IS NULL FROM event_location WHERE event_id = 102", Boolean.class)).isTrue();
    }

    // ---------------------------------------------------------------- findNearby

    @Test
    void nearbyWithNullFiltersOrdersByDistanceAndExcludesCancelledAndUnlocated() {
        List<NearbyEventLocation> rows = repository.findNearby(
                new NearbyQuery(CT_LAT, CT_LNG, 50_000, null, null, null, 100));

        assertThat(rows).extracting(r -> r.location().eventId()).containsExactly(1L, 2L, 3L);
        assertThat(rows.get(0).distanceMeters()).isCloseTo(0.0, within(0.01));
        // 0.01 degrees of latitude is about 1,109 m at this latitude on the WGS84 spheroid.
        assertThat(rows.get(1).distanceMeters()).isCloseTo(1109.0, within(15.0));
        assertThat(rows.get(2).distanceMeters()).isBetween(38_000.0, 43_000.0);
    }

    @Test
    void nearbyRadiusIsInMetres() {
        assertThat(searchNearby(CT_LAT, CT_LNG, 1000, null, null, null, 100)).containsExactly(1L);
        assertThat(searchNearby(CT_LAT, CT_LNG, 2000, null, null, null, 100)).containsExactly(1L, 2L);
        assertThat(searchNearby(CT_LAT, CT_LNG, 0, null, null, null, 100)).containsExactly(1L);
    }

    @Test
    void nearbyDateFiltersUseOverlap() {
        Instant may15 = Instant.parse("2030-05-15T00:00:00Z");
        Instant jun15 = Instant.parse("2030-06-15T00:00:00Z");

        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, may15, null, null, 100)).containsExactly(2L, 3L);
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, null, jun15, null, 100)).containsExactly(1L, 2L);
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, may15, jun15, null, 100)).containsExactly(2L);
        // Event 1 runs 18:00-21:00; a window starting during it still matches.
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, Instant.parse("2030-05-01T20:00:00Z"),
                Instant.parse("2030-05-01T20:30:00Z"), null, 100)).containsExactly(1L);
        // Event 2 has no end time: from == start matches, one second later does not.
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, JUN_1, JUN_1, null, 100)).containsExactly(2L);
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, JUN_1.plusSeconds(1), jun15, null, 100)).isEmpty();
    }

    @Test
    void nearbyCategoryIsExactAndCombinesWithDates() {
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, null, null, "Music", 100)).containsExactly(1L, 3L);
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, null, null, "music", 100)).isEmpty();
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, Instant.parse("2030-05-15T00:00:00Z"), null,
                "Music", 100)).containsExactly(3L);
    }

    @Test
    void nearbyRespectsLimit() {
        assertThat(searchNearby(CT_LAT, CT_LNG, 50_000, null, null, null, 2)).containsExactly(1L, 2L);
    }

    // ---------------------------------------------------------------- findInBounds

    @Test
    void boundsReturnsPublishedLocatedEventsOrderedByStart() {
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, null, null, null, 100)).containsExactly(1L, 2L, 3L);
    }

    @Test
    void boundsEdgesAreInclusive() {
        // Event 1 sits exactly on the north-east corner; event 2 sits on the east edge.
        assertThat(searchBounds(-34.0, 18.0, CT_LAT, CT_LNG, null, null, null, 100)).containsExactly(1L, 2L);
        // Moving the east edge just west of both points excludes them.
        assertThat(searchBounds(-34.0, 18.0, CT_LAT, CT_LNG - 0.0001, null, null, null, 100)).isEmpty();
    }

    @Test
    void boundsCrossingAntimeridianCoversBothSides() {
        assertThat(searchBounds(-25.0, 175.0, -10.0, -170.0, null, null, null, 100)).containsExactly(20L, 21L);
        // The same longitudes without crossing (west < east) is the other side of the world.
        assertThat(searchBounds(-25.0, -170.0, -10.0, 175.0, null, null, null, 100)).containsExactly(22L);
        // Filters apply to both halves.
        assertThat(searchBounds(-25.0, 175.0, -10.0, -170.0, JUL_1, null, null, 100)).containsExactly(21L);
    }

    @Test
    void boundsAppliesCategoryDateAndLimit() {
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, null, null, "Music", 100)).containsExactly(1L, 3L);
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, Instant.parse("2030-05-15T00:00:00Z"), null, null, 100))
                .containsExactly(2L, 3L);
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, null, Instant.parse("2030-06-15T00:00:00Z"), "Sport", 100))
                .containsExactly(2L);
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, null, null, null, 1)).containsExactly(1L);
    }

    @Test
    void boundsCombinesCategoryWithDateWindow() {
        Instant may15 = Instant.parse("2030-05-15T00:00:00Z");
        // Music events are 1 and 3; only 3 overlaps a window starting May 15.
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, may15, null, "Music", 100)).containsExactly(3L);
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, may15, null, "music", 100)).isEmpty();
        assertThat(searchBounds(-34.5, 18.0, -33.5, 19.0, null, Instant.parse("2030-05-02T00:00:00Z"), "Music", 100))
                .containsExactly(1L);
    }

    // ---------------------------------------------------------------- helpers

    private int upsert(long id, long version, String category, String status, Instant start, Instant end,
                       Double lat, Double lng) {
        return upsert(id, version, category, status, start, end, lat, lng, "Event " + id);
    }

    private int upsert(long id, long version, String category, String status, Instant start, Instant end,
                       Double lat, Double lng, String title) {
        return repository.upsert(new EventLocation(id, version, title, category, status, start, end,
                "Venue " + id, lat, lng, NOW));
    }

    private List<Long> searchNearby(double lat, double lng, double radius, Instant from, Instant to,
                                    String category, int limit) {
        return repository.findNearby(new NearbyQuery(lat, lng, radius, from, to, category, limit)).stream()
                .map(r -> r.location().eventId()).toList();
    }

    private List<Long> searchBounds(double south, double west, double north, double east, Instant from,
                                    Instant to, String category, int limit) {
        return repository.findInBounds(new BoundsQuery(south, west, north, east, from, to, category, limit))
                .stream().map(EventLocation::eventId).toList();
    }
}
