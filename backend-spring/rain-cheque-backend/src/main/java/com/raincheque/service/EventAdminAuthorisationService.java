package com.raincheque.service;

import com.raincheque.entity.Event;
import com.raincheque.entity.User;
import com.raincheque.exception.ResourceNotFoundException;
import com.raincheque.repository.EventAdminAssignmentRepository;
import com.raincheque.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Event-level authorisation for admin features (ticket scanning, check-in, attendance).
 *
 * <ul>
 *   <li>{@code ADMIN}: may manage every event.</li>
 *   <li>{@code VENUE_ADMIN}: may manage only events they are assigned to
 *       ({@code event_admin_assignments}).</li>
 *   <li>Everyone else, including customers ({@code USER}): no access.</li>
 * </ul>
 *
 * <p>Callers that are not allowed get {@link AccessDeniedException} (HTTP 403) whether or not the
 * event exists, so event IDs cannot be probed. Only ADMIN users see 404 for unknown events.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventAdminAuthorisationService {

    private final EventAdminAssignmentRepository assignmentRepository;
    private final EventRepository eventRepository;

    /** True if the user may manage the event. Does not check that the event exists. */
    @Transactional(readOnly = true)
    public boolean canManage(User user, Long eventId) {
        if (user == null || user.getId() == null || user.getRole() == null || eventId == null) {
            return false;
        }
        return switch (user.getRole()) {
            case ADMIN -> true;
            case VENUE_ADMIN -> assignmentRepository.existsByEventIdAndUserId(eventId, user.getId());
            default -> false;
        };
    }

    /**
     * Returns the event if the user may manage it.
     *
     * @throws AccessDeniedException     if the user may not manage the event (403)
     * @throws ResourceNotFoundException if an ADMIN asks for an event that does not exist (404)
     */
    @Transactional(readOnly = true)
    public Event requireManageableEvent(User user, Long eventId) {
        if (!canManage(user, eventId)) {
            log.warn("Event admin access denied: userId={}, eventId={}",
                    user != null ? user.getId() : null, eventId);
            throw new AccessDeniedException("Access denied");
        }
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    /** Events the user may manage, newest start time first. Empty for users without access. */
    @Transactional(readOnly = true)
    public Page<Event> findManageableEvents(User user, Pageable pageable) {
        if (user == null || user.getId() == null || user.getRole() == null) {
            return Page.empty(pageable);
        }
        return switch (user.getRole()) {
            case ADMIN -> eventRepository.findAll(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "startTime")));
            case VENUE_ADMIN -> assignmentRepository.findEventsByUserId(user.getId(),
                    PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                            Sort.by(Sort.Direction.DESC, "event.startTime")));
            default -> Page.empty(pageable);
        };
    }
}
