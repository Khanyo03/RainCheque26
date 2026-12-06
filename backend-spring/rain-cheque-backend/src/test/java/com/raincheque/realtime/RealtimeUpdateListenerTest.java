package com.raincheque.realtime;

import com.raincheque.discovery.DiscoveryEventSummary;
import com.raincheque.discovery.DiscoveryService;
import com.raincheque.location.EventLocationChanged;
import com.raincheque.messaging.EventLifecycleType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RealtimeUpdateListenerTest {

    private static final Instant AT = Instant.parse("2026-11-01T09:30:12Z");

    private final DiscoveryService discovery = mock(DiscoveryService.class);
    private final RealtimeBroadcaster broadcaster = mock(RealtimeBroadcaster.class);
    private final RealtimeUpdateListener listener = new RealtimeUpdateListener(discovery, broadcaster);

    private static DiscoveryEventSummary summary() {
        return new DiscoveryEventSummary(42L, 3L, "Summer Fest", "Music", "Grand Arena",
                Instant.parse("2026-12-20T16:00:00Z"), Instant.parse("2026-12-20T19:00:00Z"),
                -33.9, 18.4, null, new BigDecimal("120.50"), "/events/42");
    }

    private static EventLocationChanged change(EventLifecycleType type, String status) {
        return new EventLocationChanged(42L, 3L, type, status, AT);
    }

    private DiscoveryEventUpdate sent() {
        ArgumentCaptor<DiscoveryEventUpdate> c = ArgumentCaptor.forClass(DiscoveryEventUpdate.class);
        verify(broadcaster).broadcast(c.capture());
        return c.getValue();
    }

    @Test
    void publishedWithSummaryBroadcastsUpsert() {
        when(discovery.findPublishedEvent(42L)).thenReturn(Optional.of(summary()));
        listener.onLocationChanged(change(EventLifecycleType.EVENT_PUBLISHED, "PUBLISHED"));
        assertThat(sent()).isEqualTo(DiscoveryEventUpdate.upserted(summary(), AT));
    }

    @Test
    void publishedButRowNoLongerPublicBroadcastsRemoved() {
        when(discovery.findPublishedEvent(42L)).thenReturn(Optional.empty());
        listener.onLocationChanged(change(EventLifecycleType.EVENT_UPDATED, "PUBLISHED"));
        assertThat(sent()).isEqualTo(DiscoveryEventUpdate.removed(42L, 3L, AT));
    }

    @Test
    void cancelledBroadcastsRemovedWithoutLookup() {
        listener.onLocationChanged(change(EventLifecycleType.EVENT_CANCELLED, "CANCELLED"));
        assertThat(sent()).isEqualTo(DiscoveryEventUpdate.removed(42L, 3L, AT));
        verify(discovery, never()).findPublishedEvent(anyLong());
    }

    @Test
    void draftStatusBroadcastsRemovedWithoutLookup() {
        listener.onLocationChanged(change(EventLifecycleType.EVENT_UPDATED, "DRAFT"));
        assertThat(sent().type()).isEqualTo(DiscoveryUpdateType.EVENT_REMOVED);
        verify(discovery, never()).findPublishedEvent(anyLong());
    }

    @Test
    void broadcasterFailureIsSwallowed() {
        when(discovery.findPublishedEvent(42L)).thenReturn(Optional.of(summary()));
        doThrow(new IllegalStateException("broker down")).when(broadcaster).broadcast(org.mockito.ArgumentMatchers.any());
        assertThatCode(() -> listener.onLocationChanged(change(EventLifecycleType.EVENT_PUBLISHED, "PUBLISHED")))
                .doesNotThrowAnyException();
    }

    @Test
    void lookupFailureIsSwallowed() {
        when(discovery.findPublishedEvent(42L)).thenThrow(new IllegalStateException("db down"));
        assertThatCode(() -> listener.onLocationChanged(change(EventLifecycleType.EVENT_PUBLISHED, "PUBLISHED")))
                .doesNotThrowAnyException();
        verify(broadcaster, never()).broadcast(org.mockito.ArgumentMatchers.any());
    }
}
