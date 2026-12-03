package com.raincheque.discovery;

import com.raincheque.dto.ErrorResponse;
import com.raincheque.exception.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * Public event discovery API.
 *
 * <p>Numeric bounds are {@code required = false} on purpose: the validator reports every missing
 * or invalid parameter together in one 400 response (see {@code GlobalExceptionHandler}).
 * {@code from}/{@code to} are ISO-8601 date-times with an offset ({@code Z} or {@code +02:00});
 * they are converted to UTC instants. No Cache-Control header is sent, so the snapshot refetch
 * after a WebSocket reconnect is never served stale.
 *
 * <p><b>Filters.</b>
 * <ul>
 *   <li>Date window: an event matches when it overlaps {@code [from, to]}, i.e. its end (or its start
 *       when it has no end) is {@code >= from} and its start is {@code <= to}. Both ends are inclusive,
 *       and either may be omitted. {@code from} must not be after {@code to}.</li>
 *   <li>{@code from}/{@code to} are UTC instants and <b>require an offset</b>. A value without one,
 *       such as {@code 2026-12-20T00:00:00}, returns 400 with a {@code fieldErrors} entry for that
 *       parameter.</li>
 *   <li>{@code category}: a single value, trimmed, matched exactly and case-sensitively against the
 *       stored category (same as {@code /api/v1/events}). Blank means no filter; max 100 characters.</li>
 *   <li>{@code limit}: default 100, minimum 1, values above 200 are clamped to 200. The response
 *       {@code limit} is the effective value, and {@code truncated} is true when the result is full.</li>
 *   <li>Filters combine with AND.</li>
 * </ul>
 *
 * <p>The OpenAPI annotations are documentation only. The controller (and so its documentation) exists
 * only when {@code raincheque.location.enabled=true}.
 */
@RestController
@RequestMapping("/api/v1/discovery")
@ConditionalOnProperty(prefix = "raincheque.location", name = "enabled", havingValue = "true")
@Tag(name = "Discovery", description = "Public, map-oriented search of published events. No authentication required.")
public class DiscoveryController {

    private static final String JSON = "application/json";

    private static final String ERROR_VALIDATION_EXAMPLE = """
            {"timestamp":"2026-12-01T10:15:30Z","status":400,"error":"Bad Request",
             "message":"Invalid location query",
             "fieldErrors":[{"field":"radiusMeters","message":"must be greater than 0 and at most 50000 metres"}]}""";

    private static final String ERROR_TYPE_MISMATCH_EXAMPLE = """
            {"timestamp":"2026-12-01T10:15:30Z","status":400,"error":"Bad Request",
             "message":"Invalid request parameter",
             "fieldErrors":[{"field":"from","message":"must be an ISO-8601 date-time with a UTC offset, e.g. 2026-12-20T00:00:00Z or 2026-12-20T00:00:00+02:00"}]}""";

    private static final String ERROR_ID_TYPE_MISMATCH_EXAMPLE = """
            {"timestamp":"2026-12-01T10:15:30Z","status":400,"error":"Bad Request",
             "message":"Invalid request parameter",
             "fieldErrors":[{"field":"eventId","message":"has an invalid value or format"}]}""";

    private static final String ERROR_NOT_FOUND_EXAMPLE = """
            {"status":404,"error":"Not Found","message":"Event not found"}""";

    private final DiscoveryService discoveryService;

    public DiscoveryController(DiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    @Operation(summary = "Search published events in a map viewport",
            description = "Returns published events whose location lies inside the bounding box. "
                    + "If west is greater than east the box crosses the antimeridian. "
                    + "The box may span at most 5 degrees in each direction. "
                    + "All filters combine with AND. Public endpoint.",
            security = {})
    @ApiResponse(responseCode = "200", description = "Matching events",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = DiscoverySearchResponse.class)))
    @ApiResponse(responseCode = "400", description = "Invalid or missing parameters; all problems are reported together",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = ErrorResponse.class),
                    examples = {
                            @ExampleObject(name = "Validation failure", value = ERROR_VALIDATION_EXAMPLE),
                            @ExampleObject(name = "Type mismatch", value = ERROR_TYPE_MISMATCH_EXAMPLE)}))
    @GetMapping("/events")
    public DiscoverySearchResponse searchEvents(
            @Parameter(description = "Northern edge of the viewport, in degrees latitude (-90 to 90). Required.", example = "-26.0")
            @RequestParam(required = false) Double north,
            @Parameter(description = "Southern edge of the viewport, in degrees latitude (-90 to 90). Required.", example = "-27.0")
            @RequestParam(required = false) Double south,
            @Parameter(description = "Eastern edge of the viewport, in degrees longitude (-180 to 180). Required. "
                    + "If west is greater than east the box crosses the antimeridian.", example = "29.0")
            @RequestParam(required = false) Double east,
            @Parameter(description = "Western edge of the viewport, in degrees longitude (-180 to 180). Required. "
                    + "The box spans at most 5 degrees in each direction.", example = "28.0")
            @RequestParam(required = false) Double west,
            @Parameter(description = "Start of the date window: ISO-8601 date-time with an offset (Z or +02:00), read as UTC. "
                    + "Events overlapping [from, to] match; both ends are inclusive.", example = "2026-12-20T00:00:00Z")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @Parameter(description = "End of the date window: ISO-8601 date-time with an offset, read as UTC. Inclusive. "
                    + "Must not be before from.", example = "2026-12-31T23:59:59Z")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @Parameter(description = "Exact, case-sensitive category (max 100 characters). Valid values come from "
                    + "GET /api/v1/events/categories. Blank means no filter.", example = "MUSIC")
            @RequestParam(required = false) String category,
            @Parameter(description = "Maximum number of results. Default 100, minimum 1; values above 200 are clamped to 200.",
                    example = "100")
            @RequestParam(required = false) Integer limit) {
        return discoveryService.searchBounds(south, west, north, east,
                from == null ? null : from.toInstant(),
                to == null ? null : to.toInstant(),
                category, limit);
    }

    /**
     * Single published event. Unknown, draft, cancelled and non-positive IDs all return the same
     * generic 404, so the response never reveals that an unpublished event exists. A non-numeric ID
     * is a 400 via the type-mismatch handler. {@code distanceMeters} is always null here.
     */
    @Operation(summary = "Get one published event",
            description = "Unknown, unpublished (draft or cancelled) and non-positive IDs all return the same "
                    + "404. distanceMeters is always null. Public endpoint.",
            security = {})
    @ApiResponse(responseCode = "200", description = "The event",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = DiscoveryEventSummary.class)))
    @ApiResponse(responseCode = "400", description = "The event ID is not a number",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = ErrorResponse.class),
                    examples = @ExampleObject(name = "Type mismatch", value = ERROR_ID_TYPE_MISMATCH_EXAMPLE)))
    @ApiResponse(responseCode = "404", description = "No published event with this ID",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = ErrorResponse.class),
                    examples = @ExampleObject(name = "Not found", value = ERROR_NOT_FOUND_EXAMPLE)))
    @GetMapping("/events/{eventId}")
    public DiscoveryEventSummary getEvent(
            @Parameter(description = "Event ID (positive integer)", example = "7") @PathVariable long eventId) {
        if (eventId <= 0) {
            throw new ResourceNotFoundException("Event not found");
        }
        return discoveryService.findPublishedEvent(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    /**
     * Nearby search. Query params are named {@code latitude}/{@code longitude}/{@code radiusMeters}
     * so they match the validator's field names in 400 {@code fieldErrors}. The radius is in metres.
     * The literal {@code /events/nearby} takes precedence over a future {@code /events/{eventId}}.
     */
    @Operation(summary = "Search published events near a point",
            description = "Returns published events within radiusMeters of the point, each with its "
                    + "distanceMeters from that point. All filters combine with AND. Public endpoint.",
            security = {})
    @ApiResponse(responseCode = "200", description = "Matching events",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = DiscoverySearchResponse.class)))
    @ApiResponse(responseCode = "400", description = "Invalid or missing parameters; all problems are reported together",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = ErrorResponse.class),
                    examples = {
                            @ExampleObject(name = "Validation failure", value = ERROR_VALIDATION_EXAMPLE),
                            @ExampleObject(name = "Type mismatch", value = ERROR_TYPE_MISMATCH_EXAMPLE)}))
    @GetMapping("/events/nearby")
    public DiscoverySearchResponse searchNearby(
            @Parameter(description = "Latitude of the search centre, in degrees (-90 to 90). Required.", example = "-26.2041")
            @RequestParam(required = false) Double latitude,
            @Parameter(description = "Longitude of the search centre, in degrees (-180 to 180). Required.", example = "28.0473")
            @RequestParam(required = false) Double longitude,
            @Parameter(description = "Search radius in metres. Must be greater than 0 and at most 50000. Required.",
                    example = "5000")
            @RequestParam(required = false) Double radiusMeters,
            @Parameter(description = "Start of the date window: ISO-8601 date-time with an offset (Z or +02:00), read as UTC. "
                    + "Events overlapping [from, to] match; both ends are inclusive.", example = "2026-12-20T00:00:00Z")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @Parameter(description = "End of the date window: ISO-8601 date-time with an offset, read as UTC. Inclusive. "
                    + "Must not be before from.", example = "2026-12-31T23:59:59Z")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @Parameter(description = "Exact, case-sensitive category (max 100 characters). Valid values come from "
                    + "GET /api/v1/events/categories. Blank means no filter.", example = "MUSIC")
            @RequestParam(required = false) String category,
            @Parameter(description = "Maximum number of results. Default 100, minimum 1; values above 200 are clamped to 200.",
                    example = "100")
            @RequestParam(required = false) Integer limit) {
        return discoveryService.searchNearby(latitude, longitude, radiusMeters,
                from == null ? null : from.toInstant(),
                to == null ? null : to.toInstant(),
                category, limit);
    }
}
