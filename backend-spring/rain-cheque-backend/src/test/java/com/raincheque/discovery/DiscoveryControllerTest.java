package com.raincheque.discovery;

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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Controller slice: security filters are off here; see DiscoveryControllerSecurityTest. */
@WebMvcTest(properties = "raincheque.location.enabled=true")
@AutoConfigureMockMvc(addFilters = false)
class DiscoveryControllerTest {

    /** Explicit config so the slice does not pick up the main class (@EnableJpaAuditing needs JPA). */
    @Configuration
    @Import({DiscoveryController.class, GlobalExceptionHandler.class})
    static class Config {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DiscoveryService discoveryService;

    private static final String URL = "/api/v1/discovery/events";
    private static final String NEARBY_URL = "/api/v1/discovery/events/nearby";

    @Test
    void returnsSummariesWithIsoUtcTimesAndOnlyPublicFields() throws Exception {
        DiscoveryEventSummary s = new DiscoveryEventSummary(7L, 3, "Jazz Night", "MUSIC", "Blue Hall",
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-20T21:00:00Z"),
                -26.2, 28.04, null, new BigDecimal("150.00"), "/events/7");
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(s), 1, 100, false));

        mockMvc.perform(get(URL).param("north", "-26").param("south", "-27")
                        .param("east", "29").param("west", "28"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.limit").value(100))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.items[0].id").value(7))
                .andExpect(jsonPath("$.items[0].startTime").value("2026-12-20T18:00:00Z"))
                .andExpect(jsonPath("$.items[0].endTime").value("2026-12-20T21:00:00Z"))
                .andExpect(jsonPath("$.items[0].minPrice").value(150.00))
                .andExpect(jsonPath("$.items[0].detailsPath").value("/events/7"))
                .andExpect(jsonPath("$.items[0].*").value(org.hamcrest.Matchers.hasSize(12)))
                .andExpect(jsonPath("$.items[0].organizerId").doesNotExist())
                .andExpect(jsonPath("$.items[0].status").doesNotExist());
    }

    @Test
    void passesParametersThrough() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 50, false));

        mockMvc.perform(get(URL).param("north", "-26").param("south", "-27")
                        .param("east", "29").param("west", "28")
                        .param("from", "2026-12-20T00:00:00Z")
                        .param("to", "2026-12-21T02:00:00+02:00")
                        .param("category", "MUSIC").param("limit", "50"))
                .andExpect(status().isOk());

        // service signature: south, west, north, east, from, to, category, limit
        verify(discoveryService).searchBounds(eq(-27.0), eq(28.0), eq(-26.0), eq(29.0),
                eq(Instant.parse("2026-12-20T00:00:00Z")), eq(Instant.parse("2026-12-21T00:00:00Z")),
                eq("MUSIC"), eq(50));
    }

    @Test
    void missingOptionalParametersArePassedAsNull() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));

        mockMvc.perform(get(URL)).andExpect(status().isOk());

        verify(discoveryService).searchBounds(isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), isNull());
    }

    @Test
    void invalidQueryReturns400WithFieldErrors() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new InvalidLocationQueryException(List.of(
                        new Violation("north", "is required"),
                        new Violation("limit", "must be positive"))));

        mockMvc.perform(get(URL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid location query"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("north"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("is required"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("limit"));
    }

    @Test
    void nonNumericCoordinateReturns400() throws Exception {
        mockMvc.perform(get(URL).param("north", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("north"));
        verifyNoInteractions(discoveryService);
    }

    private static DiscoveryEventSummary nearbySummary(long id, double distance) {
        return new DiscoveryEventSummary(id, 1, "E" + id, "MUSIC", "Hall",
                Instant.parse("2026-12-20T18:00:00Z"), null, -26.2, 28.04, distance,
                new BigDecimal("10.00"), "/events/" + id);
    }

    @Test
    void nearbyReturnsDistancesInServiceOrderAndPassesParams() throws Exception {
        when(discoveryService.searchNearby(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(
                        List.of(nearbySummary(9L, 120.5), nearbySummary(3L, 800.0)), 2, 50, false));

        mockMvc.perform(get(NEARBY_URL).param("latitude", "-26.2").param("longitude", "28.04")
                        .param("radiusMeters", "5000")
                        .param("from", "2026-12-20T02:00:00+02:00")
                        .param("to", "2026-12-21T00:00:00Z")
                        .param("category", "MUSIC").param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.items[0].id").value(9))
                .andExpect(jsonPath("$.items[0].distanceMeters").value(120.5))
                .andExpect(jsonPath("$.items[1].id").value(3))
                .andExpect(jsonPath("$.items[1].distanceMeters").value(800.0));

        verify(discoveryService).searchNearby(eq(-26.2), eq(28.04), eq(5000.0),
                eq(Instant.parse("2026-12-20T00:00:00Z")), eq(Instant.parse("2026-12-21T00:00:00Z")),
                eq("MUSIC"), eq(50));
    }

    @Test
    void nearbyInvalidQueryReturns400WithRequestParamNames() throws Exception {
        when(discoveryService.searchNearby(any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new InvalidLocationQueryException(List.of(
                        new Violation("latitude", "is required"),
                        new Violation("radiusMeters", "must be greater than 0"))));

        mockMvc.perform(get(NEARBY_URL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("latitude"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("radiusMeters"));
    }

    @Test
    void nearbyNonNumericLatitudeReturns400() throws Exception {
        mockMvc.perform(get(NEARBY_URL).param("latitude", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("latitude"));
        verifyNoInteractions(discoveryService);
    }

    @Test
    void nearbyLiteralPathIsNotCapturedByEventsHandler() throws Exception {
        when(discoveryService.searchNearby(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));

        mockMvc.perform(get(NEARBY_URL)).andExpect(status().isOk());

        verify(discoveryService).searchNearby(isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull());
        verify(discoveryService, never()).searchBounds(any(), any(), any(), any(), any(), any(), any(), any());
        verify(discoveryService, never()).findPublishedEvent(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void eventByIdReturns200WithSummaryAndNoCacheControl() throws Exception {
        when(discoveryService.findPublishedEvent(7L)).thenReturn(java.util.Optional.of(
                new DiscoveryEventSummary(7L, 3, "Jazz Night", "MUSIC", "Blue Hall",
                        Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-20T21:00:00Z"),
                        -26.2, 28.04, null, new BigDecimal("150.00"), "/events/7")));

        mockMvc.perform(get(URL + "/7"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().doesNotExist("Cache-Control"))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.title").value("Jazz Night"))
                .andExpect(jsonPath("$.startTime").value("2026-12-20T18:00:00Z"))
                .andExpect(jsonPath("$.minPrice").value(150.00))
                .andExpect(jsonPath("$.detailsPath").value("/events/7"))
                .andExpect(jsonPath("$.distanceMeters").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist());
    }

    @Test
    void eventByIdReturnsStandard404WhenNotPublishedOrUnknown() throws Exception {
        when(discoveryService.findPublishedEvent(99L)).thenReturn(java.util.Optional.empty());

        mockMvc.perform(get(URL + "/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Event not found"));
    }

    @Test
    void eventByIdNonNumericReturns400() throws Exception {
        mockMvc.perform(get(URL + "/abc")).andExpect(status().isBadRequest());
        verifyNoInteractions(discoveryService);
    }

    @Test
    void eventByIdNonPositiveReturns404WithoutLookup() throws Exception {
        mockMvc.perform(get(URL + "/0")).andExpect(status().isNotFound());
        mockMvc.perform(get(URL + "/-5")).andExpect(status().isNotFound());
        verifyNoInteractions(discoveryService);
    }

    @Test
    void limitAboveMaximumReachesServiceUnchanged() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 200, false));

        mockMvc.perform(get(URL).param("north", "-26").param("south", "-27")
                        .param("east", "29").param("west", "28").param("limit", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limit").value(200));

        verify(discoveryService).searchBounds(any(), any(), any(), any(), isNull(), isNull(), isNull(), eq(1000));
    }

    @Test
    void malformedDateReturns400() throws Exception {
        mockMvc.perform(get(URL).param("from", "yesterday"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("from"));
        verifyNoInteractions(discoveryService);
    }
}
