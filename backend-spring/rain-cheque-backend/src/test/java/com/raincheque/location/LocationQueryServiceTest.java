package com.raincheque.location;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class LocationQueryServiceTest {

    private final EventLocationRepository repository = mock(EventLocationRepository.class);
    private final LocationQueryService service = new LocationQueryService(repository, new LocationProperties());

    @Test
    void nearbyPassesNormalisedQueryToRepository() {
        when(repository.findNearby(any())).thenReturn(List.of());
        Instant from = Instant.parse("2026-06-01T00:00:00Z");

        assertThat(service.nearby(-26.2, 28.04, 2500.0, from, null, " Music ", null)).isEmpty();

        ArgumentCaptor<NearbyQuery> captor = ArgumentCaptor.forClass(NearbyQuery.class);
        verify(repository).findNearby(captor.capture());
        assertThat(captor.getValue())
                .isEqualTo(new NearbyQuery(-26.2, 28.04, 2500.0, from, null, "Music", 100));
    }

    @Test
    void inBoundsPassesNormalisedQueryToRepository() {
        when(repository.findInBounds(any())).thenReturn(List.of());

        service.inBounds(0.0, 178.0, 1.0, -178.0, null, null, "  ", 999);

        ArgumentCaptor<BoundsQuery> captor = ArgumentCaptor.forClass(BoundsQuery.class);
        verify(repository).findInBounds(captor.capture());
        assertThat(captor.getValue())
                .isEqualTo(new BoundsQuery(0.0, 178.0, 1.0, -178.0, null, null, null, 200));
    }

    @Test
    void invalidInputNeverReachesRepository() {
        assertThatThrownBy(() -> service.nearby(91.0, 0.0, 10.0, null, null, null, null))
                .isInstanceOf(InvalidLocationQueryException.class);
        assertThatThrownBy(() -> service.inBounds(0.0, 0.0, 10.0, 1.0, null, null, null, null))
                .isInstanceOf(InvalidLocationQueryException.class);
        verifyNoInteractions(repository);
    }
}
