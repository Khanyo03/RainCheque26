package com.raincheque.service;

import com.raincheque.dto.AttendanceSummaryResponse;
import com.raincheque.dto.CheckInRecordResponse;
import com.raincheque.dto.ScannerEventResponse;
import com.raincheque.entity.Booking;
import com.raincheque.entity.TicketStatus;
import com.raincheque.entity.User;
import com.raincheque.payment.PaymentStatus;
import com.raincheque.repository.TicketRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Read operations for the admin ticket scanner. Every method checks event-level access through
 * {@link EventAdminAuthorisationService}.
 */
@Service
public class TicketScannerService {

    private final EventAdminAuthorisationService authorisationService;
    private final TicketRepository ticketRepository;
    private final Clock clock;

    @Autowired
    public TicketScannerService(EventAdminAuthorisationService authorisationService,
                                TicketRepository ticketRepository) {
        this(authorisationService, ticketRepository, Clock.systemUTC());
    }

    TicketScannerService(EventAdminAuthorisationService authorisationService,
                         TicketRepository ticketRepository, Clock clock) {
        this.authorisationService = authorisationService;
        this.ticketRepository = ticketRepository;
        this.clock = clock;
    }

    /** Events the admin may scan tickets for. */
    @Transactional(readOnly = true)
    public Page<ScannerEventResponse> listScannableEvents(User admin, Pageable pageable) {
        return authorisationService.findManageableEvents(admin, pageable).map(ScannerEventResponse::from);
    }

    /** Scanner header details for one event. 403 if the admin may not manage it. */
    @Transactional(readOnly = true)
    public ScannerEventResponse getScannerEvent(User admin, Long eventId) {
        return ScannerEventResponse.from(authorisationService.requireManageableEvent(admin, eventId));
    }

    /** Checked-in, remaining and total eligible tickets. 403 if the admin may not manage the event. */
    @Transactional(readOnly = true)
    public AttendanceSummaryResponse getAttendanceSummary(User admin, Long eventId) {
        authorisationService.requireManageableEvent(admin, eventId);
        long checkedIn = ticketRepository.countTicketsByEventAndStatus(eventId, TicketStatus.USED);
        long remaining = ticketRepository.countAdmittable(eventId, TicketStatus.ACTIVE,
                Booking.BookingStatus.CONFIRMED, PaymentStatus.REFUNDED);
        Instant now = clock.instant();
        return AttendanceSummaryResponse.of(eventId, checkedIn, remaining, now);
    }

    /** Recent check-ins, newest first. 403 if the admin may not manage the event. */
    @Transactional(readOnly = true)
    public Page<CheckInRecordResponse> listCheckIns(User admin, Long eventId, Pageable pageable) {
        authorisationService.requireManageableEvent(admin, eventId);
        return ticketRepository.findCheckIns(eventId, TicketStatus.USED, pageable).map(CheckInRecordResponse::from);
    }
}
