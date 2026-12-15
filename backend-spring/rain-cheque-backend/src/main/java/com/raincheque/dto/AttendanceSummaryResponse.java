package com.raincheque.dto;

import java.time.Instant;

/**
 * Attendance counts for one event, calculated on the server.
 *
 * <ul>
 *   <li>{@code checkedInCount}: tickets checked in (status USED).</li>
 *   <li>{@code notCheckedInCount}: tickets that could still be checked in (ACTIVE, booking
 *       CONFIRMED, no refunded payment), the same rules the scan endpoint applies.</li>
 *   <li>{@code totalEligibleTickets}: the sum of the two. Cancelled, expired, unpaid and refunded
 *       tickets that were never checked in are excluded.</li>
 * </ul>
 */
public record AttendanceSummaryResponse(
        Long eventId,
        long totalEligibleTickets,
        long checkedInCount,
        long notCheckedInCount,
        double checkInPercentage,
        Instant generatedAt
) {
    public static AttendanceSummaryResponse of(Long eventId, long checkedIn, long notCheckedIn, Instant now) {
        long total = checkedIn + notCheckedIn;
        double percentage = total == 0 ? 0.0 : Math.round(checkedIn * 1000.0 / total) / 10.0;
        return new AttendanceSummaryResponse(eventId, total, checkedIn, notCheckedIn, percentage, now);
    }
}
