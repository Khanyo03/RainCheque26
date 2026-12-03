package com.raincheque.discovery;

import com.raincheque.location.EventLocation;
import com.raincheque.location.EventLocationRepository;
import com.raincheque.location.LocationProperties;
import com.raincheque.location.LocationQueryService;
import com.raincheque.location.NearbyEventLocation;
import com.raincheque.repository.TicketTierRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Public event discovery. Combines the geographic projection ({@code event_location}) with ticket
 * prices.
 *
 * <p>Deliberate trade-off (modular monolith): the minimum price is read from the JPA
 * {@code ticket_tiers} table at request time with one batched query, instead of being copied into
 * the projection. Price rule: lowest {@code price} among tiers with {@code is_active = true},
 * matching the event details response. Sales windows are not considered.
 *
 * <p>Input validation is delegated to {@link LocationQueryService}, which throws
 * {@link com.raincheque.location.InvalidLocationQueryException}.
 */
@Service
@ConditionalOnProperty(prefix = "raincheque.location", name = "enabled", havingValue = "true")
public class DiscoveryService {

    static final String PUBLISHED = "PUBLISHED";
    static final String DETAILS_PATH_PREFIX = "/events/";

    private final LocationQueryService locationQueryService;
    private final EventLocationRepository locationRepository;
    private final TicketTierRepository ticketTierRepository;
    private final LocationProperties properties;

    public DiscoveryService(LocationQueryService locationQueryService,
                            EventLocationRepository locationRepository,
                            TicketTierRepository ticketTierRepository,
                            LocationProperties properties) {
        this.locationQueryService = locationQueryService;
        this.locationRepository = locationRepository;
        this.ticketTierRepository = ticketTierRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public DiscoverySearchResponse searchBounds(Double south, Double west, Double north, Double east,
                                                Instant from, Instant to, String category, Integer limit) {
        List<EventLocation> rows = locationQueryService.inBounds(south, west, north, east,
                from, to, category, limit);
        Map<Long, BigDecimal> prices = pricesFor(rows.stream().map(EventLocation::eventId).toList());
        List<DiscoveryEventSummary> items = rows.stream()
                .map(r -> toSummary(r, null, prices.get(r.eventId())))
                .toList();
        return response(items, limit);
    }

    @Transactional(readOnly = true)
    public DiscoverySearchResponse searchNearby(Double latitude, Double longitude, Double radiusMeters,
                                                Instant from, Instant to, String category, Integer limit) {
        List<NearbyEventLocation> rows = locationQueryService.nearby(latitude, longitude, radiusMeters,
                from, to, category, limit);
        Map<Long, BigDecimal> prices = pricesFor(
                rows.stream().map(r -> r.location().eventId()).toList());
        List<DiscoveryEventSummary> items = rows.stream()
                .map(r -> toSummary(r.location(), r.distanceMeters(), prices.get(r.location().eventId())))
                .toList();
        return response(items, limit);
    }

    /** Empty unless the projection row exists and is PUBLISHED. */
    @Transactional(readOnly = true)
    public Optional<DiscoveryEventSummary> findPublishedEvent(long eventId) {
        return locationRepository.findById(eventId)
                .filter(l -> PUBLISHED.equals(l.status()))
                .map(l -> toSummary(l, null,
                        pricesFor(List.of(l.eventId())).get(l.eventId())));
    }

    private Map<Long, BigDecimal> pricesFor(List<Long> eventIds) {
        if (eventIds.isEmpty()) {
            return Map.of();
        }
        return ticketTierRepository.findMinActivePriceByEventIds(eventIds);
    }

    /** {@code truncated} means "there may be more": the page is exactly full. */
    private DiscoverySearchResponse response(List<DiscoveryEventSummary> items, Integer requestedLimit) {
        int limit = effectiveLimit(requestedLimit);
        return new DiscoverySearchResponse(items, items.size(), limit, items.size() == limit);
    }

    private int effectiveLimit(Integer requested) {
        if (requested == null) {
            return properties.getDefaultLimit();
        }
        return Math.min(requested, properties.getMaxLimit());
    }

    private static DiscoveryEventSummary toSummary(EventLocation l, Double distance, BigDecimal minPrice) {
        return new DiscoveryEventSummary(l.eventId(), l.eventVersion(), l.title(), l.category(),
                l.venueName(), l.startTimeUtc(), l.endTimeUtc(), l.latitude(), l.longitude(),
                distance, minPrice, DETAILS_PATH_PREFIX + l.eventId());
    }
}
