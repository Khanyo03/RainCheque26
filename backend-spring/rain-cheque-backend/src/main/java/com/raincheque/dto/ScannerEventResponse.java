package com.raincheque.dto;

import com.raincheque.entity.Event;

import java.time.LocalDateTime;

/** Minimal event details for the admin ticket scanner (event selector and scanner header). */
public record ScannerEventResponse(
        Long id,
        String title,
        LocalDateTime startTime,
        LocalDateTime endTime,
        String status,
        String venueName
) {
    public static ScannerEventResponse from(Event event) {
        return new ScannerEventResponse(
                event.getId(),
                event.getTitle(),
                event.getStartTime(),
                event.getEndTime(),
                event.getStatus() != null ? event.getStatus().name() : null,
                event.getVenue() != null ? event.getVenue().getName() : null);
    }
}
