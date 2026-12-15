package com.raincheque.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * Scan outcome. Ticket details are included only when the ticket was recognised; holder details
 * only when it belongs to the scanned event. No email, phone or payment data.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TicketScanResponse(
        TicketScanResult result,
        boolean admitted,
        String message,
        Long eventId,
        String ticketReference,
        String ticketType,
        String seatNumber,
        String holderName,
        Instant checkedInAt
) {
    public static TicketScanResponse rejected(TicketScanResult result, Long eventId) {
        return new TicketScanResponse(result, false, result.defaultMessage(), eventId,
                null, null, null, null, null);
    }
}
