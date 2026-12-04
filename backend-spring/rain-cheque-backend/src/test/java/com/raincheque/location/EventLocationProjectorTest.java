package com.raincheque.location;

import com.raincheque.messaging.EventLifecycleMessage;
import com.raincheque.messaging.EventLifecycleMessageValidator;
import com.raincheque.messaging.EventLifecyclePayload;
import com.raincheque.messaging.EventLifecycleType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EventLocationProjectorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant START = Instant.parse("2026-12-20T16:00:00Z");

    private final EventLocationRepository repo = mock(EventLocationRepository.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final EventLocationProjector projector = new EventLocationProjector(
            repo, new EventLifecycleMessageValidator(), Clock.fixed(NOW, ZoneOffset.UTC), meters);

    private double count(String outcome) {
        return meters.get(EventLocationProjector.METRIC_NAME).tag("outcome", outcome).counter().count();
    }

    private static EventLifecycleMessage msg(EventLifecycleType type, long version, String status,
                                             Double lat, Double lng, Instant start) {
        EventLifecyclePayload p = new EventLifecyclePayload(42L, "Summer Fest", "Music", "Grand Arena",
                "1 Main Road", lat, lng, start, start == null ? null : start.plusSeconds(10800),
                new BigDecimal("120.50"), status);
        return new EventLifecycleMessage(UUID.randomUUID(), 42L, type, version, NOW, 1, p);
    }

    private EventLocation captured() {
        ArgumentCaptor<EventLocation> c = ArgumentCaptor.forClass(EventLocation.class);
        verify(repo).upsert(c.capture());
        return c.getValue();
    }

    @Test
    void publishedMapsAllFieldsAndKeepsUtcInstants() {
        when(repo.upsert(any())).thenReturn(1);
        ProjectionOutcome outcome = projector.apply(msg(EventLifecycleType.EVENT_PUBLISHED, 1, "PUBLISHED",
                -33.9249, 18.4241, START));
        EventLocation loc = captured();
        assertThat(outcome).isEqualTo(ProjectionOutcome.APPLIED);
        assertThat(loc.eventId()).isEqualTo(42L);
        assertThat(loc.eventVersion()).isEqualTo(1);
        assertThat(loc.status()).isEqualTo("PUBLISHED");
        assertThat(loc.startTimeUtc()).isEqualTo(START);
        assertThat(loc.endTimeUtc()).isEqualTo(START.plusSeconds(10800));
        assertThat(loc.latitude()).isEqualTo(-33.9249);
        assertThat(loc.longitude()).isEqualTo(18.4241);
        assertThat(loc.venueName()).isEqualTo("Grand Arena");
        assertThat(loc.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void staleOrDuplicateReportsNotApplied() {
        when(repo.upsert(any())).thenReturn(0);
        assertThat(projector.apply(msg(EventLifecycleType.EVENT_UPDATED, 1, "PUBLISHED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.IGNORED_STALE_OR_DUPLICATE);
    }

    // Out-of-order cases. The mock returns what the real upsert's version guard would:
    // 1 row when the message version is higher than the stored one (or no row exists), else 0.

    @Test
    void olderVersionAfterNewerIsIgnored() {
        when(repo.upsert(any())).thenReturn(1, 0);
        assertThat(projector.apply(msg(EventLifecycleType.EVENT_UPDATED, 3, "PUBLISHED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.APPLIED);
        assertThat(projector.apply(msg(EventLifecycleType.EVENT_UPDATED, 2, "PUBLISHED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.IGNORED_STALE_OR_DUPLICATE);
        assertThat(count("applied")).isEqualTo(1.0);
        assertThat(count("ignored")).isEqualTo(1.0);
    }

    @Test
    void olderUpdateAfterCancellationIsIgnored() {
        when(repo.upsert(any())).thenReturn(1, 0);
        assertThat(projector.apply(msg(EventLifecycleType.EVENT_CANCELLED, 4, "CANCELLED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.APPLIED);
        assertThat(projector.apply(msg(EventLifecycleType.EVENT_UPDATED, 3, "PUBLISHED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.IGNORED_STALE_OR_DUPLICATE);
        ArgumentCaptor<EventLocation> c = ArgumentCaptor.forClass(EventLocation.class);
        verify(repo, times(2)).upsert(c.capture());
        // Each message is passed with its own version so the SQL guard can compare it.
        assertThat(c.getAllValues()).extracting(EventLocation::eventVersion).containsExactly(4L, 3L);
    }

    @Test
    void duplicateRedeliveryIsIgnoredWithoutException() {
        when(repo.upsert(any())).thenReturn(1, 0);
        EventLifecycleMessage m = msg(EventLifecycleType.EVENT_PUBLISHED, 2, "PUBLISHED", 1.0, 1.0, START);
        assertThat(projector.apply(m)).isEqualTo(ProjectionOutcome.APPLIED);
        assertThatCode(() -> assertThat(projector.apply(m))
                .isEqualTo(ProjectionOutcome.IGNORED_STALE_OR_DUPLICATE)).doesNotThrowAnyException();
        assertThat(count("ignored")).isEqualTo(1.0);
    }

    @Test
    void firstSeenEventIsAppliedWhateverItsVersion() {
        when(repo.upsert(any())).thenReturn(1);
        assertThat(projector.apply(msg(EventLifecycleType.EVENT_UPDATED, 5, "PUBLISHED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.APPLIED);
        assertThat(captured().eventVersion()).isEqualTo(5L);
        assertThat(count("applied")).isEqualTo(1.0);
        assertThat(count("ignored")).isZero();
    }

    @Test
    void updatedWithNonPublishedStatusIsStoredWithThatStatus() {
        when(repo.upsert(any())).thenReturn(1);
        projector.apply(msg(EventLifecycleType.EVENT_UPDATED, 3, "DRAFT", 1.0, 1.0, START));
        assertThat(captured().status()).isEqualTo("DRAFT");
    }

    @Test
    void cancelledIsStoredAsCancelledNotDeleted() {
        when(repo.upsert(any())).thenReturn(1);
        // Delete-cancel messages carry the pre-delete payload status (PUBLISHED).
        projector.apply(msg(EventLifecycleType.EVENT_CANCELLED, 5, "PUBLISHED", 1.0, 1.0, START));
        EventLocation loc = captured();
        assertThat(loc.status()).isEqualTo("CANCELLED");
        assertThat(loc.eventVersion()).isEqualTo(5);
    }

    @Test
    void missingOrPartialOrOutOfRangeCoordinatesAreStoredAsNoLocation() {
        when(repo.upsert(any())).thenReturn(1);
        projector.apply(msg(EventLifecycleType.EVENT_PUBLISHED, 1, "PUBLISHED", null, null, START));
        projector.apply(msg(EventLifecycleType.EVENT_PUBLISHED, 2, "PUBLISHED", 10.0, null, START));
        projector.apply(msg(EventLifecycleType.EVENT_PUBLISHED, 3, "PUBLISHED", 95.0, 10.0, START));
        ArgumentCaptor<EventLocation> c = ArgumentCaptor.forClass(EventLocation.class);
        verify(repo, org.mockito.Mockito.times(3)).upsert(c.capture());
        assertThat(c.getAllValues()).allSatisfy(l -> {
            assertThat(l.latitude()).isNull();
            assertThat(l.longitude()).isNull();
        });
    }

    private EventLocationProjector withPublisher(org.springframework.context.ApplicationEventPublisher publisher) {
        return new EventLocationProjector(repo, new EventLifecycleMessageValidator(),
                Clock.fixed(NOW, ZoneOffset.UTC), meters, publisher);
    }

    @Test
    void appliedMessagePublishesExactlyOneChangeEvent() {
        org.springframework.context.ApplicationEventPublisher publisher =
                mock(org.springframework.context.ApplicationEventPublisher.class);
        when(repo.upsert(any())).thenReturn(1);
        withPublisher(publisher).apply(msg(EventLifecycleType.EVENT_CANCELLED, 7, "PUBLISHED", 1.0, 1.0, START));
        ArgumentCaptor<Object> c = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(1)).publishEvent(c.capture());
        assertThat(c.getValue()).isEqualTo(new EventLocationChanged(
                42L, 7, EventLifecycleType.EVENT_CANCELLED, "CANCELLED", NOW));
    }

    @Test
    void ignoredMessagePublishesNothing() {
        org.springframework.context.ApplicationEventPublisher publisher =
                mock(org.springframework.context.ApplicationEventPublisher.class);
        when(repo.upsert(any())).thenReturn(0);
        withPublisher(publisher).apply(msg(EventLifecycleType.EVENT_UPDATED, 1, "PUBLISHED", 1.0, 1.0, START));
        verify(publisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void publishFailureDoesNotChangeOutcome() {
        org.springframework.context.ApplicationEventPublisher publisher =
                mock(org.springframework.context.ApplicationEventPublisher.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("boom")).when(publisher).publishEvent(any(Object.class));
        when(repo.upsert(any())).thenReturn(1);
        assertThat(withPublisher(publisher)
                .apply(msg(EventLifecycleType.EVENT_PUBLISHED, 1, "PUBLISHED", 1.0, 1.0, START)))
                .isEqualTo(ProjectionOutcome.APPLIED);
    }

    @Test
    void invalidMessageIsRejectedWithoutTouchingRepository() {
        EventLifecycleMessage bad = msg(EventLifecycleType.EVENT_PUBLISHED, 1, " ", 1.0, 1.0, START);
        assertThatThrownBy(() -> projector.apply(bad)).isInstanceOf(IllegalArgumentException.class);
        EventLifecycleMessage noStart = msg(EventLifecycleType.EVENT_PUBLISHED, 1, "PUBLISHED", 1.0, 1.0, null);
        assertThatThrownBy(() -> projector.apply(noStart)).isInstanceOf(IllegalArgumentException.class);
        verify(repo, never()).upsert(any());
    }
}
