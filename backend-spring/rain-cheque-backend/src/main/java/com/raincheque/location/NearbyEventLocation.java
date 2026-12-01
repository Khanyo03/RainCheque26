package com.raincheque.location;

/** A projection row returned by a nearby search, with its geodesic distance from the search origin. */
public record NearbyEventLocation(EventLocation location, double distanceMeters) {
}
