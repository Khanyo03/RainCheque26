package com.raincheque.location;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression guard for the stale-version rule in the upsert SQL. Real PostgreSQL behaviour is
 * covered by the later Testcontainers integration tests.
 */
class JdbcEventLocationRepositoryTest {

    private static String normalised(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }

    @Test
    void upsertSqlUpdatesOnlyWhenIncomingVersionIsStrictlyHigher() {
        String sql = normalised(JdbcEventLocationRepository.UPSERT_SQL);
        assertThat(sql).contains("ON CONFLICT (event_id) DO UPDATE SET");
        assertThat(sql).endsWith("WHERE event_location.event_version < EXCLUDED.event_version");
        assertThat(sql).contains("event_version = EXCLUDED.event_version");
        // The guard must be strict: <= would re-apply duplicates.
        assertThat(sql).doesNotContain("<=");
    }

    @Test
    void upsertPassesVersionAndReturnsRowsAffected() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.update(eq(JdbcEventLocationRepository.UPSERT_SQL), any(SqlParameterSource.class))).thenReturn(0);
        JdbcEventLocationRepository repo = new JdbcEventLocationRepository(jdbc);

        Instant t = Instant.parse("2026-12-20T16:00:00Z");
        int rows = repo.upsert(new EventLocation(42L, 7L, "Title", null, "PUBLISHED", t, null, null,
                null, null, t));

        assertThat(rows).isZero();
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).update(eq(JdbcEventLocationRepository.UPSERT_SQL), params.capture());
        MapSqlParameterSource p = (MapSqlParameterSource) params.getValue();
        assertThat(p.getValue("eventId")).isEqualTo(42L);
        assertThat(p.getValue("eventVersion")).isEqualTo(7L);
    }

    @Test
    void nearbySqlUsesIndexedGeographyRadiusAndPublishedOnly() {
        String sql = normalised(JdbcEventLocationRepository.NEARBY_SQL);
        assertThat(sql).contains("ST_DWithin(location,");
        assertThat(sql).contains("ST_MakePoint(CAST(:lng AS double precision), CAST(:lat AS double precision))");
        assertThat(sql).contains("4326)::geography");
        assertThat(sql).contains("status = 'PUBLISHED'");
        assertThat(sql).contains("location IS NOT NULL");
        assertThat(sql).contains("ORDER BY distance_m ASC, start_time_utc ASC, event_id ASC");
        assertThat(sql).endsWith("LIMIT :limit");
    }

    @Test
    @SuppressWarnings("unchecked")
    void findNearbyBindsLatitudeLongitudeAndOptionalFilters() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(eq(JdbcEventLocationRepository.NEARBY_SQL), any(SqlParameterSource.class),
                any(RowMapper.class))).thenReturn(List.of());
        JdbcEventLocationRepository repo = new JdbcEventLocationRepository(jdbc);

        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        repo.findNearby(new NearbyQuery(-33.9249, 18.4241, 10_000, from, null, "Music", 100));

        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).query(eq(JdbcEventLocationRepository.NEARBY_SQL), params.capture(),
                eq(JdbcEventLocationRepository.NEARBY_ROW_MAPPER));
        MapSqlParameterSource p = (MapSqlParameterSource) params.getValue();
        assertThat(p.getValue("lat")).isEqualTo(-33.9249);
        assertThat(p.getValue("lng")).isEqualTo(18.4241);
        assertThat(p.getValue("radius")).isEqualTo(10_000.0);
        assertThat(p.getValue("from")).isEqualTo(Timestamp.from(from));
        assertThat(p.getValue("to")).isNull();
        assertThat(p.getSqlType("to")).isEqualTo(Types.TIMESTAMP);
        assertThat(p.getValue("category")).isEqualTo("Music");
        assertThat(p.getValue("limit")).isEqualTo(100);
    }

    @Test
    void nearbyRowMapperMapsLocationAndDistance() throws SQLException {
        Instant start = Instant.parse("2026-12-20T16:00:00Z");
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("event_id")).thenReturn(999101L);
        when(rs.getLong("event_version")).thenReturn(3L);
        when(rs.getString("title")).thenReturn("CBD Gig");
        when(rs.getString("category")).thenReturn("Music");
        when(rs.getString("status")).thenReturn("PUBLISHED");
        when(rs.getTimestamp("start_time_utc")).thenReturn(Timestamp.from(start));
        when(rs.getTimestamp("end_time_utc")).thenReturn(null);
        when(rs.getString("venue_name")).thenReturn("City Hall");
        when(rs.getObject("latitude")).thenReturn(-33.9249);
        when(rs.getObject("longitude")).thenReturn(18.4241);
        when(rs.getTimestamp("updated_at")).thenReturn(Timestamp.from(start));
        when(rs.getDouble("distance_m")).thenReturn(4123.5);

        NearbyEventLocation row = JdbcEventLocationRepository.NEARBY_ROW_MAPPER.mapRow(rs, 0);

        assertThat(row.distanceMeters()).isEqualTo(4123.5);
        assertThat(row.location().eventId()).isEqualTo(999101L);
        assertThat(row.location().startTimeUtc()).isEqualTo(start);
        assertThat(row.location().endTimeUtc()).isNull();
        assertThat(row.location().latitude()).isEqualTo(-33.9249);
        assertThat(row.location().longitude()).isEqualTo(18.4241);
    }

    @Test
    void boundsSqlUsesPlanarEnvelopeInWestSouthEastNorthOrder() {
        String sql = normalised(JdbcEventLocationRepository.BOUNDS_SQL);
        assertThat(sql).contains("ST_Intersects(location::geometry, ST_MakeEnvelope("
                + "CAST(:west AS double precision), CAST(:south AS double precision), "
                + "CAST(:east AS double precision), CAST(:north AS double precision), 4326))");
        assertThat(sql).doesNotContain("::geography");
        assertThat(sql).contains("status = 'PUBLISHED'");
        assertThat(sql).contains("location IS NOT NULL");
        assertThat(sql).contains("COALESCE(end_time_utc, start_time_utc) >= CAST(:from AS timestamptz)");
        assertThat(sql).contains("category = CAST(:category AS varchar)");
        assertThat(sql).contains("ORDER BY start_time_utc ASC, event_id ASC");
        assertThat(sql).endsWith("LIMIT :limit");
    }

    @Test
    void antimeridianSqlSplitsIntoWestTo180AndMinus180ToEast() {
        String sql = normalised(JdbcEventLocationRepository.BOUNDS_ANTIMERIDIAN_SQL);
        assertThat(sql).contains("ST_MakeEnvelope(CAST(:west AS double precision), "
                + "CAST(:south AS double precision), 180, CAST(:north AS double precision), 4326)");
        assertThat(sql).contains(" OR ST_Intersects(location::geometry, ST_MakeEnvelope(-180, "
                + "CAST(:south AS double precision), CAST(:east AS double precision), "
                + "CAST(:north AS double precision), 4326))");
        assertThat(sql).contains("ORDER BY start_time_utc ASC, event_id ASC");
        assertThat(sql).endsWith("LIMIT :limit");
    }

    @Test
    @SuppressWarnings("unchecked")
    void findInBoundsBindsCornersAndOptionalFilters() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(any(String.class), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        JdbcEventLocationRepository repo = new JdbcEventLocationRepository(jdbc);

        Instant to = Instant.parse("2026-12-31T23:59:59Z");
        repo.findInBounds(new BoundsQuery(-34.5, 18.0, -33.5, 19.0, null, to, null, 50));

        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).query(eq(JdbcEventLocationRepository.BOUNDS_SQL), params.capture(),
                eq(JdbcEventLocationRepository.ROW_MAPPER));
        MapSqlParameterSource p = (MapSqlParameterSource) params.getValue();
        assertThat(p.getValue("south")).isEqualTo(-34.5);
        assertThat(p.getValue("west")).isEqualTo(18.0);
        assertThat(p.getValue("north")).isEqualTo(-33.5);
        assertThat(p.getValue("east")).isEqualTo(19.0);
        assertThat(p.getValue("from")).isNull();
        assertThat(p.getSqlType("from")).isEqualTo(Types.TIMESTAMP);
        assertThat(p.getValue("to")).isEqualTo(Timestamp.from(to));
        assertThat(p.getValue("category")).isNull();
        assertThat(p.getSqlType("category")).isEqualTo(Types.VARCHAR);
        assertThat(p.getValue("limit")).isEqualTo(50);
    }

    @Test
    @SuppressWarnings("unchecked")
    void findInBoundsUsesAntimeridianSqlWhenWestIsGreaterThanEast() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(any(String.class), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        JdbcEventLocationRepository repo = new JdbcEventLocationRepository(jdbc);

        BoundsQuery q = new BoundsQuery(-20, 170, -10, -170, null, null, null, 100);
        assertThat(q.crossesAntimeridian()).isTrue();
        repo.findInBounds(q);

        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).query(eq(JdbcEventLocationRepository.BOUNDS_ANTIMERIDIAN_SQL), params.capture(),
                eq(JdbcEventLocationRepository.ROW_MAPPER));
        MapSqlParameterSource p = (MapSqlParameterSource) params.getValue();
        assertThat(p.getValue("west")).isEqualTo(170.0);
        assertThat(p.getValue("east")).isEqualTo(-170.0);
    }

    @Test
    void boundsQueryRejectsValuesTheSqlCannotUse() {
        assertThatThrownBy(() -> new BoundsQuery(-33, 18, -34, 19, null, null, null, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundsQuery(-34, 18, -33, 19, null, null, null, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundsQuery(Double.NaN, 18, -33, 19, null, null, null, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundsQuery(-34, 18, -33, Double.POSITIVE_INFINITY, null, null, null, 10))
                .isInstanceOf(IllegalArgumentException.class);
        // west > east is an antimeridian viewport, not an error.
        assertThat(new BoundsQuery(-20, 170, -10, -170, null, null, null, 10).crossesAntimeridian()).isTrue();
        assertThat(new BoundsQuery(-34, 18, -33, 19, null, null, null, 10).crossesAntimeridian()).isFalse();
    }

    @Test
    void nearbyQueryRejectsValuesTheSqlCannotUse() {
        assertThatThrownBy(() -> new NearbyQuery(0, 0, 1000, null, null, null, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NearbyQuery(0, 0, -1, null, null, null, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NearbyQuery(Double.NaN, 0, 1000, null, null, null, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
