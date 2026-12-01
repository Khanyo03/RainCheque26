package com.raincheque.location;

import java.util.List;
import java.util.Optional;

/** Persistence port for the {@code event_location} projection. */
public interface EventLocationRepository {

    /**
     * Inserts or updates the row only if {@code loc.eventVersion()} is higher than the stored version.
     *
     * @return rows affected; 0 means the message was a duplicate or stale and was ignored
     */
    int upsert(EventLocation loc);

    Optional<EventLocation> findById(long eventId);

    long count();

    /**
     * Returns PUBLISHED events with a location within {@code q.radiusMeters()} of the origin, filtered
     * by the optional date window and category, ordered by distance, then start time, then event ID,
     * and capped at {@code q.limit()} rows.
     */
    List<NearbyEventLocation> findNearby(NearbyQuery q);

    /**
     * Returns PUBLISHED events with a location inside the latitude/longitude rectangle of {@code q}
     * (edges inclusive), filtered by the optional date window and category, ordered by start time, then
     * event ID, and capped at {@code q.limit()} rows. A viewport with {@code west > east} is treated as
     * crossing the antimeridian.
     */
    List<EventLocation> findInBounds(BoundsQuery q);
}
