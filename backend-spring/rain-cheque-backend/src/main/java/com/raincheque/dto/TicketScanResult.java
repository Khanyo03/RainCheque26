package com.raincheque.dto;

/**
 * Stable result codes for POST /api/v1/admin/events/{eventId}/tickets/scan.
 * UNAUTHORISED_EVENT is returned as HTTP 403 by the access check, never in a 200 body.
 */
public enum TicketScanResult {
    VALID_CHECKED_IN("Ticket accepted. Customer checked in."),
    ALREADY_CHECKED_IN("This ticket has already been used."),
    INVALID_TICKET("Ticket not recognised. Do not admit."),
    WRONG_EVENT("This ticket is for a different event."),
    CANCELLED("This ticket has been cancelled."),
    REFUNDED("This ticket has been refunded."),
    PAYMENT_NOT_CONFIRMED("Payment for this ticket is not confirmed."),
    UNAUTHORISED_EVENT("You are not authorised to scan tickets for this event.");

    private final String defaultMessage;

    TicketScanResult(String defaultMessage) {
        this.defaultMessage = defaultMessage;
    }

    public String defaultMessage() {
        return defaultMessage;
    }

    public boolean admitted() {
        return this == VALID_CHECKED_IN;
    }
}
