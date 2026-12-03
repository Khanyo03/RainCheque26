package com.raincheque.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.exception.GlobalExceptionHandler;
import com.raincheque.location.InvalidLocationQueryException;
import com.raincheque.location.InvalidLocationQueryException.Violation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Pins the exact JSON key sets of the public discovery responses (FR-7). Adding a field to a
 * response DTO fails this test and forces a privacy review before the key set is updated here.
 */
@WebMvcTest(properties = "raincheque.location.enabled=true")
@AutoConfigureMockMvc(addFilters = false)
class DiscoveryApiContractTest {

    @Configuration
    @Import({DiscoveryController.class, GlobalExceptionHandler.class})
    static class Config {
    }

    private static final Set<String> SUMMARY_KEYS = Set.of("id", "version", "title", "category", "venueName",
            "startTime", "endTime", "latitude", "longitude", "distanceMeters", "minPrice", "detailsPath");
    private static final Set<String> SEARCH_KEYS = Set.of("items", "count", "limit", "truncated");
    private static final Set<String> ERROR_KEYS = Set.of("timestamp", "status", "error", "message", "fieldErrors");
    private static final Set<String> FIELD_ERROR_KEYS = Set.of("field", "message");

    private static final String URL = "/api/v1/discovery/events";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private DiscoveryService discoveryService;

    private static DiscoveryEventSummary summary() {
        return new DiscoveryEventSummary(7L, 3, "Jazz Night", "MUSIC", "Blue Hall",
                Instant.parse("2026-12-20T18:00:00Z"), null, -26.2, 28.04, null, null, "/events/7");
    }

    private JsonNode json(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    void searchResponseAndItemKeySetsArePinned() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(summary()), 1, 100, false));

        JsonNode body = json(mockMvc.perform(get(URL)));

        assertThat(keys(body)).isEqualTo(SEARCH_KEYS);
        assertThat(keys(body.get("items").get(0))).isEqualTo(SUMMARY_KEYS);
    }

    @Test
    void nearbyResponseUsesTheSameKeySets() throws Exception {
        when(discoveryService.searchNearby(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(summary()), 1, 100, false));

        JsonNode body = json(mockMvc.perform(get(URL + "/nearby")));

        assertThat(keys(body)).isEqualTo(SEARCH_KEYS);
        assertThat(keys(body.get("items").get(0))).isEqualTo(SUMMARY_KEYS);
    }

    @Test
    void eventByIdKeySetIsPinned() throws Exception {
        when(discoveryService.findPublishedEvent(7L)).thenReturn(Optional.of(summary()));

        assertThat(keys(json(mockMvc.perform(get(URL + "/7"))))).isEqualTo(SUMMARY_KEYS);
    }

    @Test
    void summaryKeySetMatchesRecordComponents() throws Exception {
        // Also guards the pinned set itself against drifting from the record.
        Set<String> components = new HashSet<>();
        for (var c : DiscoveryEventSummary.class.getRecordComponents()) {
            components.add(c.getName());
        }
        assertThat(components).isEqualTo(SUMMARY_KEYS);
    }

    @Test
    void validationErrorKeySetIsPinned() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new InvalidLocationQueryException(List.of(new Violation("north", "is required"))));

        JsonNode body = json(mockMvc.perform(get(URL)));

        assertThat(keys(body)).isEqualTo(ERROR_KEYS);
        assertThat(keys(body.get("fieldErrors").get(0))).isEqualTo(FIELD_ERROR_KEYS);
    }

    @Test
    void notFoundErrorKeySetIsPinned() throws Exception {
        when(discoveryService.findPublishedEvent(99L)).thenReturn(Optional.empty());

        JsonNode body = json(mockMvc.perform(get(URL + "/99")));

        assertThat(keys(body)).isEqualTo(ERROR_KEYS);
    }

    @Test
    void priceIsSerialisedAsNumber() throws Exception {
        when(discoveryService.findPublishedEvent(7L)).thenReturn(Optional.of(new DiscoveryEventSummary(
                7L, 1, "t", "c", "v", Instant.parse("2026-12-20T18:00:00Z"), null, 0.0, 0.0, null,
                new BigDecimal("12.50"), "/events/7")));

        assertThat(json(mockMvc.perform(get(URL + "/7"))).get("minPrice").isNumber()).isTrue();
    }
}
