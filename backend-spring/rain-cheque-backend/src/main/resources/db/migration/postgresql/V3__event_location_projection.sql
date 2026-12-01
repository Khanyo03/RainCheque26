CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE event_location (
    event_id      BIGINT PRIMARY KEY,
    event_version BIGINT NOT NULL,
    title         VARCHAR(255) NOT NULL,
    category      VARCHAR(100),
    status        VARCHAR(32) NOT NULL,
    start_time_utc TIMESTAMPTZ NOT NULL,
    end_time_utc  TIMESTAMPTZ,
    venue_name    VARCHAR(255),
    latitude      DOUBLE PRECISION,
    longitude     DOUBLE PRECISION,
    location      geography(Point, 4326),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_event_location_lat CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    CONSTRAINT chk_event_location_lon CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT chk_event_location_lat_lon_pair CHECK ((latitude IS NULL) = (longitude IS NULL))
);

CREATE INDEX idx_event_location_geo ON event_location USING GIST (location);
CREATE INDEX idx_event_location_status_start ON event_location (status, start_time_utc);

COMMENT ON TABLE event_location IS
    'Read projection of event lifecycle messages for map discovery. Not a source of truth. Cancelled rows are kept as version markers (status=CANCELLED) so stale messages can be rejected.';
