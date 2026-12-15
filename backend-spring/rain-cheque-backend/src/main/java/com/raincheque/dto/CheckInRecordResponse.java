package com.raincheque.dto;

import com.raincheque.entity.Ticket;
import com.raincheque.entity.User;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * One check-in for the recent check-ins list. Names only: no email, phone or payment details.
 * {@code checkedInAt} treats {@code used_at} as UTC (see the API contract for older rows).
 */
public record CheckInRecordResponse(
        String ticketReference,
        String ticketType,
        String seatNumber,
        String holderName,
        Instant checkedInAt,
        String checkedInBy
) {
    public static CheckInRecordResponse from(Ticket ticket) {
        User holder = ticket.getBooking() != null ? ticket.getBooking().getUser() : null;
        User admin = ticket.getValidatedBy();
        return new CheckInRecordResponse(
                ticket.getTicketCode(),
                ticket.getTicketTier() != null ? ticket.getTicketTier().getName() : null,
                ticket.getSeatNumber(),
                holder != null ? holder.getFullName() : null,
                ticket.getUsedAt() != null ? ticket.getUsedAt().toInstant(ZoneOffset.UTC) : null,
                admin != null ? admin.getFullName() : null);
    }
}
