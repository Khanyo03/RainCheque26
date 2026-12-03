package com.raincheque.discovery;

import com.raincheque.exception.GlobalExceptionHandler;
import com.raincheque.location.BoundsQuery;
import com.raincheque.location.EventLocation;
import com.raincheque.location.EventLocationRepository;
import com.raincheque.location.LocationProperties;
import com.raincheque.location.LocationQueryService;
import com.raincheque.location.NearbyQuery;
import com.raincheque.repository.TicketTierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller + real DiscoveryService + real validator, with a mocked repository, to exercise limit
 * clamping, limit rejection and the date-offset requirement end to end.
 */
class DiscoveryLimitsEndToEndTest {

    private static final String BOUNDS = "/api/v1/discovery/events";
    private static final String NEARBY = "/api/v1/discovery/events/nearby";
    private static final Instant T = Instant.parse("2026-12-20T16:00:00Z");

    private EventLocationRepository repository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = mock(EventLocationRepository.class);
        TicketTierRepository tiers = mock(TicketTierRepository.class);
        when(tiers.findMinActivePriceByEventIds(anyCollection())).thenReturn(Map.of());
        LocationProperties props = new LocationProperties();
        DiscoveryService service = new DiscoveryService(
                new LocationQueryService(repository, props), repository, tiers, props);
        mockMvc = MockMvcBuilders.standaloneSetup(new DiscoveryController(service))
                .setControllerAdvice(new GlobalExceptionHandler(new org.springframework.mock.env.MockEnvironment()))
                .build();
    }

    private static List<EventLocation> rows(int n) {
        List<EventLocation> list = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            list.add(new EventLocation((long) i, 1L, "E" + i, "Music", "PUBLISHED", T, null, "V", -26.2, 28.04, T));
        }
        return list;
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder bounds() {
        return get(BOUNDS).param("north", "-26").param("south", "-27").param("east", "29").param("west", "28");
    }

    @Test
    void boundsLimitAboveMaxIsClampedTo200EndToEnd() throws Exception {
        when(repository.findInBounds(any())).thenReturn(List.of());

        mockMvc.perform(bounds().param("limit", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limit").value(200))
                .andExpect(jsonPath("$.truncated").value(false));

        ArgumentCaptor<BoundsQuery> captor = ArgumentCaptor.forClass(BoundsQuery.class);
        verify(repository).findInBounds(captor.capture());
        assertThat(captor.getValue().limit()).isEqualTo(200);
    }

    @Test
    void nearbyLimitAboveMaxIsClampedTo200EndToEnd() throws Exception {
        when(repository.findNearby(any())).thenReturn(List.of());

        mockMvc.perform(get(NEARBY).param("latitude", "-26.2").param("longitude", "28.04")
                        .param("radiusMeters", "5000").param("limit", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limit").value(200));

        ArgumentCaptor<NearbyQuery> captor = ArgumentCaptor.forClass(NearbyQuery.class);
        verify(repository).findNearby(captor.capture());
        assertThat(captor.getValue().limit()).isEqualTo(200);
    }

    @Test
    void omittedLimitUsesDefault100() throws Exception {
        when(repository.findInBounds(any())).thenReturn(List.of());

        mockMvc.perform(bounds())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limit").value(100));
    }

    @Test
    void zeroAndNegativeLimitReturn400WithLimitFieldError() throws Exception {
        for (String bad : new String[] {"0", "-1"}) {
            mockMvc.perform(bounds().param("limit", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("limit"));
            mockMvc.perform(get(NEARBY).param("latitude", "-26.2").param("longitude", "28.04")
                            .param("radiusMeters", "5000").param("limit", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("limit"));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void truncatedIsTrueWhenItemCountEqualsLimit() throws Exception {
        when(repository.findInBounds(any())).thenReturn(rows(2));

        mockMvc.perform(bounds().param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.limit").value(2))
                .andExpect(jsonPath("$.truncated").value(true));
    }

    @Test
    void truncatedIsFalseWhenFewerItemsThanLimit() throws Exception {
        when(repository.findInBounds(any())).thenReturn(rows(1));

        mockMvc.perform(bounds().param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.truncated").value(false));
    }

    @Test
    void dateWithoutOffsetReturns400WithHelpfulMessage() throws Exception {
        for (String param : new String[] {"from", "to"}) {
            mockMvc.perform(bounds().param(param, "2026-12-20T00:00:00"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value(param))
                    .andExpect(jsonPath("$.fieldErrors[0].message")
                            .value(org.hamcrest.Matchers.containsString("UTC offset")));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void fromAfterToReturns400() throws Exception {
        mockMvc.perform(bounds().param("from", "2026-12-21T00:00:00Z").param("to", "2026-12-20T00:00:00Z"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }
}
