package com.raincheque.service;

import com.raincheque.dto.EventAdminResponse;
import com.raincheque.dto.EventRequest;
import com.raincheque.dto.EventResponse;
import com.raincheque.entity.Event;
import com.raincheque.entity.EventAdminAssignment;
import com.raincheque.entity.User;
import com.raincheque.exception.InvalidAssignmentException;
import com.raincheque.exception.ResourceNotFoundException;
import com.raincheque.repository.EventAdminAssignmentRepository;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Manages which admins may manage (scan tickets for) an event.
 * Route-level security limits the management endpoints to ADMIN users.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventAdminAssignmentService {

    private final EventAdminAssignmentRepository assignmentRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final EventService eventService;
    private final Clock clock = Clock.systemUTC();

    /**
     * Creates an event and assigns its creator in one transaction, so a VENUE_ADMIN can always
     * scan the events they create. A null creator (no JPA principal) skips the assignment.
     */
    @Transactional
    public EventResponse createEventAndAssignCreator(EventRequest request, User creator) {
        EventResponse created = eventService.createEvent(request);
        if (creator != null && creator.getId() != null && created.getId() != null) {
            Event event = eventRepository.getReferenceById(created.getId());
            User user = userRepository.getReferenceById(creator.getId());
            assignmentRepository.save(new EventAdminAssignment(event, user, creator.getId(), clock.instant()));
            log.info("Event creator assigned as event admin: eventId={}, userId={}", created.getId(), creator.getId());
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<EventAdminResponse> listAdmins(Long eventId) {
        requireEvent(eventId);
        return assignmentRepository.findByEventIdWithUser(eventId).stream()
                .map(EventAdminResponse::from)
                .toList();
    }

    /**
     * Assigns the user with this email to the event. Idempotent: an existing assignment is returned
     * unchanged. Only VENUE_ADMIN and ADMIN users can be assigned.
     */
    @Transactional
    public EventAdminResponse assign(Long eventId, String email, User actingAdmin) {
        Event event = requireEvent(eventId);
        String normalisedEmail = email == null ? "" : email.trim();
        User user = userRepository.findByEmail(normalisedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (user.getRole() != User.Role.VENUE_ADMIN && user.getRole() != User.Role.ADMIN) {
            throw new InvalidAssignmentException("Only VENUE_ADMIN or ADMIN users can be assigned to an event");
        }

        return assignmentRepository.findByEventIdWithUser(eventId).stream()
                .filter(a -> a.getUser().getId().equals(user.getId()))
                .findFirst()
                .map(EventAdminResponse::from)
                .orElseGet(() -> {
                    EventAdminAssignment saved = assignmentRepository.save(new EventAdminAssignment(
                            event, user, actingAdmin != null ? actingAdmin.getId() : null, clock.instant()));
                    log.info("Event admin assigned: eventId={}, userId={}, by={}", eventId, user.getId(),
                            actingAdmin != null ? actingAdmin.getId() : null);
                    return EventAdminResponse.from(saved);
                });
    }

    /** Removes the assignment. Idempotent: removing a missing assignment succeeds. */
    @Transactional
    public void unassign(Long eventId, Long userId, User actingAdmin) {
        requireEvent(eventId);
        int removed = assignmentRepository.deleteByEventIdAndUserId(eventId, userId);
        if (removed > 0) {
            log.info("Event admin unassigned: eventId={}, userId={}, by={}", eventId, userId,
                    actingAdmin != null ? actingAdmin.getId() : null);
        }
    }

    private Event requireEvent(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }
}
