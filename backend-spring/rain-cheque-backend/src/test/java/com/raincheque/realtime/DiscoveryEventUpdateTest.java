package com.raincheque.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.raincheque.discovery.DiscoveryEventSummary;
import com.raincheque.messaging.EventLifecycleType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

class DiscoveryEventUpdateTest {

    /**
     * Mirrors Boot's auto-configured mapper. The builder alone registers JavaTimeModule but leaves
     * WRITE_DATES_AS_TIMESTAMPS on (Boot turns it off separately), so disable it explicitly.
     */
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json()
            .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    private static final Instant AT = Instant.parse("2026-11-01T09:30:12.345678Z");

    private static DiscoveryEventSummary summary() {
        return new DiscoveryEventSummary(42L, 3, "Summer Fest", "Music", "Grand Arena",
                Instant.parse("2026-12-20T16:00:00Z"), null, -33.9249, 18.4241, null,
                new BigDecimal("120.50"), "/events/42");
    }

    private static List<String> keys(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    void upsertJsonHasExactKeysAndIsoInstants() throws Exception {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(
                DiscoveryEventUpdate.upserted(summary(), AT)));

        assertThat(keys(json)).containsExactlyInAnyOrder("type", "eventId", "version", "occurredAt", "summary");
        assertThat(json.get("type").asText()).isEqualTo("EVENT_UPSERTED");
        assertThat(json.get("eventId").asLong()).isEqualTo(42);
        assertThat(json.get("version").asLong()).isEqualTo(3);
        assertThat(json.get("occurredAt").asText()).isEqualTo("2026-11-01T09:30:12.345678Z");
        JsonNode s = json.get("summary");
        assertThat(s.get("startTime").asText()).isEqualTo("2026-12-20T16:00:00Z");
        assertThat(s.get("endTime").isNull()).isTrue();
        assertThat(keys(s)).containsExactlyInAnyOrder("id", "version", "title", "category", "venueName",
                "startTime", "endTime", "latitude", "longitude", "distanceMeters", "minPrice", "detailsPath");
    }

    @Test
    void removeJsonHasNullSummaryButKeepsKey() throws Exception {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(
                DiscoveryEventUpdate.removed(42L, 4, AT)));

        assertThat(keys(json)).containsExactlyInAnyOrder("type", "eventId", "version", "occurredAt", "summary");
        assertThat(json.get("type").asText()).isEqualTo("EVENT_REMOVED");
        assertThat(json.get("version").asLong()).isEqualTo(4);
        assertThat(json.get("summary").isNull()).isTrue();
    }

    @Test
    void upsertTakesIdAndVersionFromSummary() {
        DiscoveryEventUpdate u = DiscoveryEventUpdate.upserted(summary(), AT);
        assertThat(u.eventId()).isEqualTo(42L);
        assertThat(u.version()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource({
            "EVENT_PUBLISHED, PUBLISHED, EVENT_UPSERTED",
            "EVENT_UPDATED, PUBLISHED, EVENT_UPSERTED",
            "EVENT_UPDATED, DRAFT, EVENT_REMOVED",
            "EVENT_UPDATED, COMPLETED, EVENT_REMOVED",
            "EVENT_PUBLISHED, CANCELLED, EVENT_REMOVED",
            "EVENT_CANCELLED, CANCELLED, EVENT_REMOVED",
            "EVENT_CANCELLED, PUBLISHED, EVENT_REMOVED"
    })
    void mapsLifecycleToUpdateType(EventLifecycleType type, String status, DiscoveryUpdateType expected) {
        assertThat(DiscoveryUpdateType.from(type, status)).isEqualTo(expected);
    }

    @Test
    void nullOrUnknownInputsAreRemoved() {
        assertThat(DiscoveryUpdateType.from(EventLifecycleType.EVENT_UPDATED, null))
                .isEqualTo(DiscoveryUpdateType.EVENT_REMOVED);
        assertThat(DiscoveryUpdateType.from(EventLifecycleType.EVENT_UPDATED, "published"))
                .isEqualTo(DiscoveryUpdateType.EVENT_REMOVED);
        assertThat(DiscoveryUpdateType.from(null, "PUBLISHED"))
                .isEqualTo(DiscoveryUpdateType.EVENT_REMOVED);
    }
}
