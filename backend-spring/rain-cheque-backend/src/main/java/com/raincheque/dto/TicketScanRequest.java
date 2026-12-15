package com.raincheque.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of POST /api/v1/admin/events/{eventId}/tickets/scan: the decoded QR text, unchanged.
 * Any other fields (status, timestamps, admin identity) are ignored; the server decides them.
 */
public record TicketScanRequest(
        @NotBlank @Size(max = 2048) String qrPayload
) {
    @Override
    public String toString() {
        // Keep the raw payload out of logs and exception messages.
        return "TicketScanRequest[qrPayload=<redacted>]";
    }
}
