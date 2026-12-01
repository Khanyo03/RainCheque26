package com.raincheque.location;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration for the location (geographic discovery) module.
 *
 * <p>Validated at startup so a misconfigured limit or radius fails fast instead of producing
 * unbounded or always-rejected queries.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "raincheque.location")
public class LocationProperties {

    /** Master switch; PostGIS/Kafka-backed beans only load when true. */
    private boolean enabled = false;
    /** On startup, enqueue EVENT_PUBLISHED for all published events when the projection is empty. */
    private boolean backfillOnStartup = true;
    /** Maximum nearby-search radius. Requirements FR-4: initially 50,000 metres. */
    @Positive
    private int maxRadiusKm = 50;
    /** Result limit used when the caller does not supply one. Requirements NFR: 100. */
    @Positive
    private int defaultLimit = 100;
    /** Requested limits above this are clamped to it. Requirements NFR: maximum 200, configurable. */
    @Positive
    private int maxLimit = 200;
    /** Maximum latitude span and maximum (antimeridian-aware) longitude span of a bounds query. */
    @Positive
    @DecimalMax("360")
    private double maxBoundsSpanDegrees = 5.0;

    @AssertTrue(message = "default-limit must not be greater than max-limit")
    boolean isDefaultLimitWithinMaxLimit() {
        return defaultLimit <= maxLimit;
    }
}
