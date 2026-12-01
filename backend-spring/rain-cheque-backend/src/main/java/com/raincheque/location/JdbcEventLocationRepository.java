package com.raincheque.location;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "raincheque.location", name = "enabled", havingValue = "true")
public class JdbcEventLocationRepository implements EventLocationRepository {

    /*
     * Version guard: the final WHERE makes ON CONFLICT update only when the incoming version is strictly
     * higher. Equal (duplicate) and lower (stale) versions affect 0 rows; a first message for an unknown
     * event inserts whatever its version. Do not remove or relax the guard. JdbcEventLocationRepositoryTest
     * checks it is present.
     */
    static final String UPSERT_SQL = """
            INSERT INTO event_location (event_id, event_version, title, category, status,
                                        start_time_utc, end_time_utc, venue_name,
                                        latitude, longitude, location, updated_at)
            VALUES (:eventId, :eventVersion, :title, :category, :status,
                    :startTime, :endTime, :venueName,
                    CAST(:lat AS double precision), CAST(:lng AS double precision),
                    CASE WHEN CAST(:lat AS double precision) IS NULL THEN NULL
                         ELSE ST_SetSRID(ST_MakePoint(CAST(:lng AS double precision),
                                                      CAST(:lat AS double precision)), 4326)::geography END,
                    :updatedAt)
            ON CONFLICT (event_id) DO UPDATE SET
                event_version  = EXCLUDED.event_version,
                title          = EXCLUDED.title,
                category       = EXCLUDED.category,
                status         = EXCLUDED.status,
                start_time_utc = EXCLUDED.start_time_utc,
                end_time_utc   = EXCLUDED.end_time_utc,
                venue_name     = EXCLUDED.venue_name,
                latitude       = EXCLUDED.latitude,
                longitude      = EXCLUDED.longitude,
                location       = EXCLUDED.location,
                updated_at     = EXCLUDED.updated_at
            WHERE event_location.event_version < EXCLUDED.event_version
            """;

    private static final String FIND_SQL = """
            SELECT event_id, event_version, title, category, status, start_time_utc, end_time_utc,
                   venue_name, latitude, longitude, updated_at
            FROM event_location WHERE event_id = :eventId
            """;

    /*
     * Radius search. The origin is cast to geography, so the radius and distance_m are in metres and
     * ST_DWithin(geography, geography, metres) can use the GiST index idx_event_location_geo.
     * ST_MakePoint takes (longitude, latitude). Cancelled rows stay in the table with status CANCELLED
     * and are excluded by the status predicate. A row overlaps the date window when it has not ended
     * before :from (end time, or start time when there is none) and starts no later than :to.
     * Category is an exact, case-sensitive match, like the existing Event API category filters.
     */
    static final String NEARBY_SQL = """
            SELECT event_id, event_version, title, category, status, start_time_utc, end_time_utc,
                   venue_name, latitude, longitude, updated_at,
                   ST_Distance(location,
                               ST_SetSRID(ST_MakePoint(CAST(:lng AS double precision),
                                                       CAST(:lat AS double precision)), 4326)::geography) AS distance_m
            FROM event_location
            WHERE status = 'PUBLISHED'
              AND location IS NOT NULL
              AND ST_DWithin(location,
                             ST_SetSRID(ST_MakePoint(CAST(:lng AS double precision),
                                                     CAST(:lat AS double precision)), 4326)::geography,
                             CAST(:radius AS double precision))
              AND (CAST(:from AS timestamptz) IS NULL
                   OR COALESCE(end_time_utc, start_time_utc) >= CAST(:from AS timestamptz))
              AND (CAST(:to AS timestamptz) IS NULL OR start_time_utc <= CAST(:to AS timestamptz))
              AND (CAST(:category AS varchar) IS NULL OR category = CAST(:category AS varchar))
            ORDER BY distance_m ASC, start_time_utc ASC, event_id ASC
            LIMIT :limit
            """;

    /*
     * Map-bounds search. The viewport is a latitude/longitude rectangle (what the user sees on a Mercator
     * map), so the test is planar: ST_Intersects(location::geometry, ST_MakeEnvelope(west, south, east,
     * north, 4326)), edges inclusive. It uses the expression index idx_event_location_geom from
     * V4__event_location_geometry_index.sql; the expression must stay exactly "location::geometry".
     *
     * Geography was rejected after testing against PostGIS 3.5: "location && envelope::geography" matched
     * points 0.05 degrees outside the east and west edges of a 1-degree box (the geography bounding box is
     * a coarse 3D box), and ST_Intersects on geography matched points 0.5 degrees south of a 30-degree-wide
     * box because geography polygon edges are great circles, not lines of latitude.
     *
     * Antimeridian: when west > east the viewport is split into west..180 and -180..east. The Java code
     * picks BOUNDS_SQL or BOUNDS_ANTIMERIDIAN_SQL, so the common case stays a single envelope and the
     * crossing case is an OR of two indexed envelopes (a BitmapOr in the plan). Filters and ordering are
     * shared and match NEARBY_SQL.
     */
    private static final String BOUNDS_SQL_TEMPLATE = """
            SELECT event_id, event_version, title, category, status, start_time_utc, end_time_utc,
                   venue_name, latitude, longitude, updated_at
            FROM event_location
            WHERE status = 'PUBLISHED'
              AND location IS NOT NULL
              AND %s
              AND (CAST(:from AS timestamptz) IS NULL
                   OR COALESCE(end_time_utc, start_time_utc) >= CAST(:from AS timestamptz))
              AND (CAST(:to AS timestamptz) IS NULL OR start_time_utc <= CAST(:to AS timestamptz))
              AND (CAST(:category AS varchar) IS NULL OR category = CAST(:category AS varchar))
            ORDER BY start_time_utc ASC, event_id ASC
            LIMIT :limit
            """;

    static final String BOUNDS_SQL = BOUNDS_SQL_TEMPLATE.formatted(
            "ST_Intersects(location::geometry, ST_MakeEnvelope(CAST(:west AS double precision), "
                    + "CAST(:south AS double precision), CAST(:east AS double precision), "
                    + "CAST(:north AS double precision), 4326))");

    static final String BOUNDS_ANTIMERIDIAN_SQL = BOUNDS_SQL_TEMPLATE.formatted(
            "(ST_Intersects(location::geometry, ST_MakeEnvelope(CAST(:west AS double precision), "
                    + "CAST(:south AS double precision), 180, CAST(:north AS double precision), 4326)) "
                    + "OR ST_Intersects(location::geometry, ST_MakeEnvelope(-180, "
                    + "CAST(:south AS double precision), CAST(:east AS double precision), "
                    + "CAST(:north AS double precision), 4326)))");

    static final RowMapper<EventLocation> ROW_MAPPER = (rs, i) -> new EventLocation(
            rs.getLong("event_id"),
            rs.getLong("event_version"),
            rs.getString("title"),
            rs.getString("category"),
            rs.getString("status"),
            rs.getTimestamp("start_time_utc").toInstant(),
            rs.getTimestamp("end_time_utc") == null ? null : rs.getTimestamp("end_time_utc").toInstant(),
            rs.getString("venue_name"),
            (Double) rs.getObject("latitude"),
            (Double) rs.getObject("longitude"),
            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toInstant());

    static final RowMapper<NearbyEventLocation> NEARBY_ROW_MAPPER = (rs, i) ->
            new NearbyEventLocation(ROW_MAPPER.mapRow(rs, i), rs.getDouble("distance_m"));

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcEventLocationRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int upsert(EventLocation loc) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("eventId", loc.eventId())
                .addValue("eventVersion", loc.eventVersion())
                .addValue("title", loc.title())
                .addValue("category", loc.category())
                .addValue("status", loc.status())
                .addValue("startTime", Timestamp.from(loc.startTimeUtc()))
                .addValue("endTime", loc.endTimeUtc() == null ? null : Timestamp.from(loc.endTimeUtc()))
                .addValue("venueName", loc.venueName())
                .addValue("lat", loc.latitude())
                .addValue("lng", loc.longitude())
                .addValue("updatedAt", Timestamp.from(loc.updatedAt()));
        return jdbc.update(UPSERT_SQL, p);
    }

    @Override
    public Optional<EventLocation> findById(long eventId) {
        List<EventLocation> rows = jdbc.query(FIND_SQL, new MapSqlParameterSource("eventId", eventId), ROW_MAPPER);
        return rows.stream().findFirst();
    }

    @Override
    public List<NearbyEventLocation> findNearby(NearbyQuery q) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("lat", q.latitude())
                .addValue("lng", q.longitude())
                .addValue("radius", q.radiusMeters())
                .addValue("from", q.from() == null ? null : Timestamp.from(q.from()), Types.TIMESTAMP)
                .addValue("to", q.to() == null ? null : Timestamp.from(q.to()), Types.TIMESTAMP)
                .addValue("category", q.category(), Types.VARCHAR)
                .addValue("limit", q.limit());
        return jdbc.query(NEARBY_SQL, p, NEARBY_ROW_MAPPER);
    }

    @Override
    public List<EventLocation> findInBounds(BoundsQuery q) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("south", q.south())
                .addValue("west", q.west())
                .addValue("north", q.north())
                .addValue("east", q.east())
                .addValue("from", q.from() == null ? null : Timestamp.from(q.from()), Types.TIMESTAMP)
                .addValue("to", q.to() == null ? null : Timestamp.from(q.to()), Types.TIMESTAMP)
                .addValue("category", q.category(), Types.VARCHAR)
                .addValue("limit", q.limit());
        String sql = q.crossesAntimeridian() ? BOUNDS_ANTIMERIDIAN_SQL : BOUNDS_SQL;
        return jdbc.query(sql, p, ROW_MAPPER);
    }

    @Override
    public long count() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM event_location", new MapSqlParameterSource(), Long.class);
        return n == null ? 0 : n;
    }
}
