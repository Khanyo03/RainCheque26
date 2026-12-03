package com.raincheque.discovery;

import com.raincheque.location.EventLocation;
import com.raincheque.location.EventLocationRepository;
import com.raincheque.location.LocationProperties;
import com.raincheque.location.LocationQueryService;
import com.raincheque.location.NearbyEventLocation;
import com.raincheque.repository.TicketTierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DiscoveryServiceTest {

    private static final Instant START = Instant.parse("2026-12-20T16:00:00Z");
    private static final Instant END = Instant.parse("2026-12-20T20:00:00Z");

    private LocationQueryService queryService;
    private EventLocationRepository locationRepository;
    private TicketTierRepository tiers;
    private DiscoveryService service;

    @BeforeEach
    void setUp() {
        queryService = mock(LocationQueryService.class);
        locationRepository = mock(EventLocationRepository.class);
        tiers = mock(TicketTierRepository.class);
        service = new DiscoveryService(queryService, locationRepository, tiers, new LocationProperties());
    }

    private static EventLocation loc(long id, String status) {
        return new EventLocation(id, 3L, "Title " + id, "MUSIC", status, START, END,
                "Venue " + id, -33.9, 18.4, START);
    }

    @Test
    void boundsMapsAllFieldsAndMergesPricesWithOneBatchedCall() {
        when(queryService.inBounds(-34.0, 18.0, -33.0, 19.0, null, null, "MUSIC", 5))
                .thenReturn(List.of(loc(1, "PUBLISHED"), loc(2, "PUBLISHED")));
        when(tiers.findMinActivePriceByEventIds(anyCollection()))
                .thenReturn(Map.of(1L, new BigDecimal("150.00")));

        DiscoverySearchResponse r = service.searchBounds(-34.0, 18.0, -33.0, 19.0, null, null, "MUSIC", 5);

        assertThat(r.items()).containsExactly(
                new DiscoveryEventSummary(1L, 3L, "Title 1", "MUSIC", "Venue 1", START, END, -33.9, 18.4,
                        null, new BigDecimal("150.00"), "/events/1"),
                new DiscoveryEventSummary(2L, 3L, "Title 2", "MUSIC", "Venue 2", START, END, -33.9, 18.4,
                        null, null, "/events/2"));
        assertThat(r.count()).isEqualTo(2);
        assertThat(r.limit()).isEqualTo(5);
        assertThat(r.truncated()).isFalse();
        verify(tiers).findMinActivePriceByEventIds(List.of(1L, 2L));
    }

    @Test
    void emptyResultSkipsPriceQuery() {
        when(queryService.inBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of());

        DiscoverySearchResponse r = service.searchBounds(1.0, 2.0, 3.0, 4.0, null, null, null, null);

        assertThat(r.items()).isEmpty();
        assertThat(r.limit()).isEqualTo(100);
        assertThat(r.truncated()).isFalse();
        verifyNoInteractions(tiers);
    }

    @Test
    void truncatedWhenPageIsExactlyFull() {
        when(queryService.inBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(loc(1, "PUBLISHED"), loc(2, "PUBLISHED")));
        when(tiers.findMinActivePriceByEventIds(anyCollection())).thenReturn(Map.of());

        assertThat(service.searchBounds(1.0, 2.0, 3.0, 4.0, null, null, null, 2).truncated()).isTrue();
    }

    @Test
    void requestedLimitAboveMaxIsClampedInResponse() {
        when(queryService.inBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of());

        assertThat(service.searchBounds(1.0, 2.0, 3.0, 4.0, null, null, null, 5000).limit()).isEqualTo(200);
    }

    @Test
    void nearbyIncludesDistance() {
        when(queryService.nearby(-33.9, 18.4, 1000.0, null, null, null, null))
                .thenReturn(List.of(new NearbyEventLocation(loc(7, "PUBLISHED"), 321.5)));
        when(tiers.findMinActivePriceByEventIds(anyCollection()))
                .thenReturn(Map.of(7L, new BigDecimal("10.00")));

        DiscoverySearchResponse r = service.searchNearby(-33.9, 18.4, 1000.0, null, null, null, null);

        assertThat(r.items()).hasSize(1);
        assertThat(r.items().get(0).distanceMeters()).isEqualTo(321.5);
        assertThat(r.items().get(0).minPrice()).isEqualByComparingTo("10.00");
        assertThat(r.items().get(0).detailsPath()).isEqualTo("/events/7");
    }

    @Test
    void findPublishedEventReturnsSummaryWithPrice() {
        when(locationRepository.findById(5L)).thenReturn(Optional.of(loc(5, "PUBLISHED")));
        when(tiers.findMinActivePriceByEventIds(anyCollection()))
                .thenReturn(Map.of(5L, new BigDecimal("99.00")));

        Optional<DiscoveryEventSummary> r = service.findPublishedEvent(5L);

        assertThat(r).isPresent();
        assertThat(r.get().minPrice()).isEqualByComparingTo("99.00");
        assertThat(r.get().distanceMeters()).isNull();
        verify(tiers).findMinActivePriceByEventIds(List.of(5L));
    }

    @Test
    void findPublishedEventIsEmptyForCancelledDraftAndMissing() {
        when(locationRepository.findById(1L)).thenReturn(Optional.of(loc(1, "CANCELLED")));
        when(locationRepository.findById(2L)).thenReturn(Optional.of(loc(2, "DRAFT")));
        when(locationRepository.findById(3L)).thenReturn(Optional.empty());

        assertThat(service.findPublishedEvent(1L)).isEmpty();
        assertThat(service.findPublishedEvent(2L)).isEmpty();
        assertThat(service.findPublishedEvent(3L)).isEmpty();
        verify(tiers, never()).findMinActivePriceByEventIds(anyCollection());
    }
}
