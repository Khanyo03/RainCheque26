-- Expression index for map-bounds queries. JdbcEventLocationRepository.BOUNDS_SQL filters with
-- ST_Intersects(location::geometry, ST_MakeEnvelope(...)) because a viewport is a planar lat/lng
-- rectangle; the geography index idx_event_location_geo (used by ST_DWithin radius search) cannot serve
-- that predicate. The indexed expression must match the query text exactly: (location::geometry).
CREATE INDEX idx_event_location_geom ON event_location USING GIST ((location::geometry));
