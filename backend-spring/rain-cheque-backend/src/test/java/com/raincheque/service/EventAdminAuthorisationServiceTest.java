package com.raincheque.service;

import com.raincheque.entity.Event;
import com.raincheque.entity.User;
import com.raincheque.exception.ResourceNotFoundException;
import com.raincheque.repository.EventAdminAssignmentRepository;
import com.raincheque.repository.EventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EventAdminAuthorisationServiceTest {

    private static final long EVENT_ID = 10L;

    private EventAdminAssignmentRepository assignmentRepository;
    private EventRepository eventRepository;
    private EventAdminAuthorisationService service;

    @BeforeEach
    void setUp() {
        assignmentRepository = mock(EventAdminAssignmentRepository.class);
        eventRepository = mock(EventRepository.class);
        service = new EventAdminAuthorisationService(assignmentRepository, eventRepository);
    }

    private static User user(long id, User.Role role) {
        User user = new User(id);
        user.setRole(role);
        return user;
    }

    @Test
    void adminCanManageAnyEventWithoutAssignment() {
        assertThat(service.canManage(user(1, User.Role.ADMIN), EVENT_ID)).isTrue();
        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void venueAdminCanManageOnlyAssignedEvents() {
        when(assignmentRepository.existsByEventIdAndUserId(EVENT_ID, 2L)).thenReturn(true);
        when(assignmentRepository.existsByEventIdAndUserId(EVENT_ID, 3L)).thenReturn(false);

        assertThat(service.canManage(user(2, User.Role.VENUE_ADMIN), EVENT_ID)).isTrue();
        assertThat(service.canManage(user(3, User.Role.VENUE_ADMIN), EVENT_ID)).isFalse();
    }

    @Test
    void customerCannotManageEvenIfAnAssignmentRowExists() {
        when(assignmentRepository.existsByEventIdAndUserId(anyLong(), anyLong())).thenReturn(true);

        assertThat(service.canManage(user(4, User.Role.USER), EVENT_ID)).isFalse();
    }

    @Test
    void missingUserOrRoleOrEventIsDenied() {
        assertThat(service.canManage(null, EVENT_ID)).isFalse();
        assertThat(service.canManage(user(1, null), EVENT_ID)).isFalse();
        assertThat(service.canManage(new User(), EVENT_ID)).isFalse();
        assertThat(service.canManage(user(1, User.Role.ADMIN), null)).isFalse();
    }

    @Test
    void unauthorisedUserGets403EvenForUnknownEvent() {
        when(assignmentRepository.existsByEventIdAndUserId(eq(999L), anyLong())).thenReturn(false);

        assertThatThrownBy(() -> service.requireManageableEvent(user(3, User.Role.VENUE_ADMIN), 999L))
                .isInstanceOf(AccessDeniedException.class);
        verify(eventRepository, never()).findById(any());
    }

    @Test
    void adminGets404ForUnknownEvent() {
        when(eventRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireManageableEvent(user(1, User.Role.ADMIN), 999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void assignedVenueAdminGetsTheEvent() {
        Event event = new Event(EVENT_ID);
        when(assignmentRepository.existsByEventIdAndUserId(EVENT_ID, 2L)).thenReturn(true);
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        assertThat(service.requireManageableEvent(user(2, User.Role.VENUE_ADMIN), EVENT_ID)).isSameAs(event);
    }

    @Test
    void manageableEventsAreScopedByRole() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Event> assigned = new PageImpl<>(List.of(new Event(EVENT_ID)));
        Page<Event> all = new PageImpl<>(List.of(new Event(EVENT_ID), new Event(11L)));
        when(assignmentRepository.findEventsByUserId(eq(2L), any(Pageable.class))).thenReturn(assigned);
        when(eventRepository.findAll(any(Pageable.class))).thenReturn(all);

        assertThat(service.findManageableEvents(user(2, User.Role.VENUE_ADMIN), pageable).getContent()).hasSize(1);
        assertThat(service.findManageableEvents(user(1, User.Role.ADMIN), pageable).getContent()).hasSize(2);
        assertThat(service.findManageableEvents(user(4, User.Role.USER), pageable).getContent()).isEmpty();
        assertThat(service.findManageableEvents(null, pageable).getContent()).isEmpty();
    }
}
