package com.raincheque.controller;

import com.raincheque.dto.EventResponse;
import com.raincheque.entity.Event;
import com.raincheque.service.EventService;
import com.raincheque.service.TicketAvailabilityPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Public (permitAll) event endpoints. Every endpoint returns PUBLISHED events only and uses
 * the public mapping (tier availability status, no exact stock counts).
 */
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {
    
    private final EventService eventService;
    private final TicketAvailabilityPolicy availabilityPolicy;

    private EventResponse toPublic(Event event) {
        return eventService.mapToPublicResponse(event, availabilityPolicy);
    }
    
    @GetMapping
    public ResponseEntity<Page<EventResponse>> getEvents(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String category) {
        Page<Event> events;
        if (category != null && !category.isBlank()) {
            events = eventService.getEventsByCategory(category, page, size);
        } else {
            events = eventService.getPublishedEvents(page, size);
        }
        return ResponseEntity.ok(events.map(this::toPublic));
    }
    
    @GetMapping("/upcoming")
    public ResponseEntity<List<EventResponse>> getUpcomingEvents(
            @RequestParam(defaultValue = "6") int limit) {
        List<Event> events = eventService.getUpcomingEvents(limit);
        return ResponseEntity.ok(events.stream().map(this::toPublic).collect(Collectors.toList()));
    }
    
    @GetMapping("/categories")
    public ResponseEntity<List<String>> getCategories() {
        return ResponseEntity.ok(eventService.getPublishedCategories());
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<EventResponse> getEvent(@PathVariable Long id) {
        return ResponseEntity.ok(toPublic(eventService.getPublishedEventById(id)));
    }
    
    @GetMapping("/search")
    public ResponseEntity<Page<EventResponse>> searchEvents(
            @RequestParam String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Page<Event> events = eventService.searchEvents(q, page, size);
        return ResponseEntity.ok(events.map(this::toPublic));
    }
}
