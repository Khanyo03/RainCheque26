package com.raincheque.discovery;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Public, map-oriented view of a published event (FR-7: public fields only).
 *
 * @param distanceMeters distance from the search origin; non-null only for nearby searches
 * @param minPrice       lowest active ticket-tier price, or null when the event has no active tier.
 *                       The platform has no per-tier currency, so none is exposed.
 * @param detailsPath    frontend route of the existing event details page
 */
@Schema(description = "Public summary of a published event")
public record DiscoveryEventSummary(
        @Schema(description = "Event ID", example = "7") Long id,
        @Schema(description = "Event version; increases on every change", example = "3") long version,
        @Schema(description = "Event title", example = "Jazz Night") String title,
        @Schema(description = "Event category", example = "MUSIC") String category,
        @Schema(description = "Name of the venue", example = "Blue Hall") String venueName,
        @Schema(description = "Start time, ISO-8601 in UTC", example = "2026-12-20T18:00:00Z") Instant startTime,
        @Schema(description = "End time, ISO-8601 in UTC; null when the event has no end time",
                example = "2026-12-20T21:00:00Z", nullable = true) Instant endTime,
        @Schema(description = "Latitude of the event location, in degrees", example = "-26.2041") Double latitude,
        @Schema(description = "Longitude of the event location, in degrees", example = "28.0473") Double longitude,
        @Schema(description = "Distance from the search point in metres. Set only by the nearby search; null otherwise.",
                nullable = true) Double distanceMeters,
        @Schema(description = "Lowest active ticket-tier price. Null when the event has no active tier. "
                + "There is no currency field.", example = "150.00", nullable = true) BigDecimal minPrice,
        @Schema(description = "Frontend route of the event details page", example = "/events/7") String detailsPath) {
}
