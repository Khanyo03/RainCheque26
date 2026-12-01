package com.raincheque.service;

import com.raincheque.dto.EventRequest;
import com.raincheque.dto.StatusRequest;
import com.raincheque.entity.Event;
import com.raincheque.entity.Event.EventStatus;
import com.raincheque.entity.Venue;
import com.raincheque.messaging.EventLifecycleOutboxWriter;
import com.raincheque.messaging.EventLifecycleType;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies which lifecycle message EventService writes for each status transition. */
class EventServiceLifecyclePublishingTest {

    private static final long ID = 7L;

    private EventRepository eventRepository;
    private VenueRepository venueRepository;
    private EventLifecycleOutboxWriter outboxWriter;
    private EventService service;
    private Venue venue;

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        venueRepository = mock(VenueRepository.class);
        outboxWriter = mock(EventLifecycleOutboxWriter.class);
        service = new EventService(eventRepository, venueRepository, outboxWriter);

        venue = new Venue();
        venue.setId(1L);
        venue.setName("Venue");
        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));
        when(eventRepository.save(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Event existing(EventStatus status) {
        Event e = new Event();
        e.setId(ID);
        e.setTitle("Old title");
        e.setVenue(venue);
        e.setStartTime(LocalDateTime.of(2030, 1, 1, 18, 0));
        e.setEndTime(LocalDateTime.of(2030, 1, 1, 21, 0));
        e.setCategory("Music");
        e.setStatus(status);
        e.setVersion(5L);
        when(eventRepository.findById(ID)).thenReturn(Optional.of(e));
        return e;
    }

    private EventRequest request() {
        return new EventRequest("New title", "desc", "short", 1L,
                LocalDateTime.of(2030, 2, 1, 18, 0), LocalDateTime.of(2030, 2, 1, 21, 0),
                "Music", false, null);
    }

    private Event details() {
        Event d = new Event();
        d.setTitle("New title");
        d.setVenue(venue);
        d.setStartTime(LocalDateTime.of(2030, 2, 1, 18, 0));
        d.setEndTime(LocalDateTime.of(2030, 2, 1, 21, 0));
        d.setCategory("Music");
        return d;
    }

    private void assertRecordedAfterFlush(Event event, EventLifecycleType type) {
        InOrder order = inOrder(eventRepository, outboxWriter);
        order.verify(eventRepository).save(event);
        order.verify(eventRepository).flush();
        order.verify(outboxWriter).record(event, type);
    }

    // ---------- request-DTO methods ----------

    @Test
    void createEventRequestWritesNoMessage() {
        service.createEvent(request());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void updateEventRequestOnDraftWritesNoMessage() {
        existing(EventStatus.DRAFT);
        service.updateEvent(ID, request());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void updateEventRequestOnPublishedWritesUpdated() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateEvent(ID, request());
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_UPDATED);
    }

    @Test
    void updateStatusDraftToPublishedWritesPublished() {
        Event e = existing(EventStatus.DRAFT);
        service.updateStatus(ID, new StatusRequest(EventStatus.PUBLISHED));
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_PUBLISHED);
    }

    @Test
    void updateStatusCancelledToPublishedWritesPublished() {
        Event e = existing(EventStatus.CANCELLED);
        service.updateStatus(ID, new StatusRequest(EventStatus.PUBLISHED));
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_PUBLISHED);
    }

    @Test
    void updateStatusPublishedToPublishedWritesUpdated() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateStatus(ID, new StatusRequest(EventStatus.PUBLISHED));
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_UPDATED);
    }

    @Test
    void updateStatusPublishedToCancelledWritesCancelled() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateStatus(ID, new StatusRequest(EventStatus.CANCELLED));
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_CANCELLED);
    }

    @Test
    void updateStatusPublishedToDraftWritesUpdated() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateStatus(ID, new StatusRequest(EventStatus.DRAFT));
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_UPDATED);
    }

    @Test
    void updateStatusPublishedToCompletedWritesUpdated() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateStatus(ID, new StatusRequest(EventStatus.COMPLETED));
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_UPDATED);
    }

    @Test
    void updateStatusDraftToCancelledWritesNoMessage() {
        existing(EventStatus.DRAFT);
        service.updateStatus(ID, new StatusRequest(EventStatus.CANCELLED));
        verifyNoInteractions(outboxWriter);
    }

    // ---------- older entity methods ----------

    @Test
    void createEventEntityWritesNoMessage() {
        service.createEvent(details());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void updateEventEntityOnDraftWritesNoMessage() {
        existing(EventStatus.DRAFT);
        service.updateEvent(ID, details());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void updateEventEntityOnPublishedWritesUpdated() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateEvent(ID, details());
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_UPDATED);
    }

    @Test
    void updateEventStatusDraftToPublishedWritesPublished() {
        Event e = existing(EventStatus.DRAFT);
        service.updateEventStatus(ID, EventStatus.PUBLISHED);
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_PUBLISHED);
    }

    @Test
    void updateEventStatusPublishedToCancelledWritesCancelled() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateEventStatus(ID, EventStatus.CANCELLED);
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_CANCELLED);
    }

    @Test
    void updateEventStatusPublishedToCompletedWritesUpdated() {
        Event e = existing(EventStatus.PUBLISHED);
        service.updateEventStatus(ID, EventStatus.COMPLETED);
        assertRecordedAfterFlush(e, EventLifecycleType.EVENT_UPDATED);
    }

    @Test
    void updateEventStatusDraftToCancelledWritesNoMessage() {
        existing(EventStatus.DRAFT);
        service.updateEventStatus(ID, EventStatus.CANCELLED);
        verifyNoInteractions(outboxWriter);
    }

    // ---------- delete ----------

    @Test
    void deletePublishedWritesCancelledWithNextVersionBeforeDelete() {
        Event e = existing(EventStatus.PUBLISHED);
        service.deleteEvent(ID);

        InOrder order = inOrder(outboxWriter, eventRepository);
        order.verify(outboxWriter).record(e, EventLifecycleType.EVENT_CANCELLED, 6L);
        order.verify(eventRepository).delete(e);
    }

    @Test
    void deleteDraftWritesNoMessage() {
        Event e = existing(EventStatus.DRAFT);
        service.deleteEvent(ID);
        verifyNoInteractions(outboxWriter);
        verify(eventRepository).delete(e);
    }

    @Test
    void deleteCancelledWritesNoMessage() {
        existing(EventStatus.CANCELLED);
        service.deleteEvent(ID);
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void unknownEventWritesNothing() {
        when(eventRepository.findById(anyLong())).thenReturn(Optional.empty());
        try {
            service.updateStatus(99L, new StatusRequest(EventStatus.PUBLISHED));
        } catch (RuntimeException expected) {
            // ResourceNotFoundException
        }
        verifyNoInteractions(outboxWriter);
    }
}
