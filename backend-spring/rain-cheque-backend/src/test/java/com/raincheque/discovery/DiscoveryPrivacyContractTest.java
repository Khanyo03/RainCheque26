package com.raincheque.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.raincheque.messaging.EventLifecycleMessage;
import com.raincheque.messaging.EventLifecyclePayload;
import com.raincheque.messaging.EventLifecycleType;
import com.raincheque.realtime.DiscoveryEventUpdate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the JSON key sets of the WebSocket update and the Kafka lifecycle message (FR-7, data
 * minimisation). Adding a field fails this test and forces a privacy review; see
 * docs/discovery/privacy-review.md.
 */
class DiscoveryPrivacyContractTest {

    private static final Set<String> UPDATE_KEYS = Set.of("type", "eventId", "version", "occurredAt", "summary");
    private static final Set<String> SUMMARY_KEYS = Set.of("id", "version", "title", "category", "venueName",
            "startTime", "endTime", "latitude", "longitude", "distanceMeters", "minPrice", "detailsPath");
    private static final Set<String> ENVELOPE_KEYS = Set.of("messageId", "eventId", "eventType", "eventVersion",
            "occurredAt", "schemaVersion", "payload");
    private static final Set<String> PAYLOAD_KEYS = Set.of("id", "title", "category", "venueName", "address",
            "latitude", "longitude", "startDate", "endDate", "ticketPrice", "status");

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static Set<String> components(Class<?> recordType) {
        Set<String> names = new HashSet<>();
        for (var c : recordType.getRecordComponents()) {
            names.add(c.getName());
        }
        return names;
    }

    private static DiscoveryEventSummary summary() {
        return new DiscoveryEventSummary(7L, 3, "Jazz Night", "MUSIC", "Blue Hall",
                Instant.parse("2026-12-20T18:00:00Z"), null, -26.2, 28.04, null, null, "/events/7");
    }

    @Test
    void upsertUpdateKeySetIsPinned() {
        JsonNode node = mapper.valueToTree(DiscoveryEventUpdate.upserted(summary(), Instant.now()));
        assertThat(keys(node)).isEqualTo(UPDATE_KEYS);
        assertThat(keys(node.get("summary"))).isEqualTo(SUMMARY_KEYS);
    }

    @Test
    void removeUpdateCarriesNoSummary() {
        JsonNode node = mapper.valueToTree(DiscoveryEventUpdate.removed(7L, 4, Instant.now()));
        assertThat(keys(node)).isEqualTo(UPDATE_KEYS);
        assertThat(node.get("summary").isNull()).isTrue();
    }

    @Test
    void updateKeySetMatchesRecordComponents() {
        assertThat(components(DiscoveryEventUpdate.class)).isEqualTo(UPDATE_KEYS);
    }

    @Test
    void lifecycleMessageAndPayloadKeySetsArePinned() {
        EventLifecyclePayload payload = new EventLifecyclePayload(7L, "Jazz Night", "MUSIC", "Blue Hall",
                "1 Main Rd, Johannesburg, South Africa", -26.2, 28.04, Instant.parse("2026-12-20T18:00:00Z"),
                null, new BigDecimal("150.00"), "PUBLISHED");
        EventLifecycleMessage message = new EventLifecycleMessage(UUID.randomUUID(), 7L,
                EventLifecycleType.EVENT_PUBLISHED, 3, Instant.now(), EventLifecycleMessage.SCHEMA_VERSION, payload);

        JsonNode node = mapper.valueToTree(message);
        assertThat(keys(node)).isEqualTo(ENVELOPE_KEYS);
        assertThat(keys(node.get("payload"))).isEqualTo(PAYLOAD_KEYS);
        assertThat(components(EventLifecyclePayload.class)).isEqualTo(PAYLOAD_KEYS);
        assertThat(components(EventLifecycleMessage.class)).isEqualTo(ENVELOPE_KEYS);
    }
}
