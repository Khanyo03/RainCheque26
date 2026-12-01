package com.raincheque.location;

import java.time.Instant;

/** Immutable read model of the {@code event_location} projection. */
public record EventLocation(
        Long eventId,
        long eventVersion,
        String title,
        String category,
        String status,
        Instant startTimeUtc,
        Instant endTimeUtc,
        String venueName,
        Double latitude,
        Double longitude,
        Instant updatedAt) {
}
