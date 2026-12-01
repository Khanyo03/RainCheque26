package com.raincheque.location;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Entry point for geographic discovery queries. Validates and normalises raw request inputs with
 * {@link LocationQueryValidator}, then queries the {@code event_location} projection.
 *
 * @throws InvalidLocationQueryException (from each method) when any input is invalid
 */
@Service
@ConditionalOnProperty(prefix = "raincheque.location", name = "enabled", havingValue = "true")
public class LocationQueryService {

    private final EventLocationRepository repository;
    private final LocationQueryValidator validator;

    public LocationQueryService(EventLocationRepository repository, LocationProperties properties) {
        this.repository = repository;
        this.validator = new LocationQueryValidator(properties);
    }

    /** Radius search; {@code radiusMeters} is in metres (requirements FR-4). */
    public List<NearbyEventLocation> nearby(Double latitude, Double longitude, Double radiusMeters,
                                            Instant from, Instant to, String category, Integer limit) {
        NearbyQuery query = validator.validateNearby(latitude, longitude, radiusMeters, from, to,
                category, limit);
        return repository.findNearby(query);
    }

    /** Map-viewport search; {@code west > east} means the viewport crosses the antimeridian. */
    public List<EventLocation> inBounds(Double south, Double west, Double north, Double east,
                                        Instant from, Instant to, String category, Integer limit) {
        BoundsQuery query = validator.validateBounds(south, west, north, east, from, to, category, limit);
        return repository.findInBounds(query);
    }
}
