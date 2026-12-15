package com.raincheque.service;

import com.raincheque.dto.TicketScanResponse;
import com.raincheque.dto.TicketScanResult;
import com.raincheque.entity.Booking;
import com.raincheque.entity.Event;
import com.raincheque.entity.Ticket;
import com.raincheque.entity.TicketStatus;
import com.raincheque.entity.User;
import com.raincheque.payment.PaymentStatus;
import com.raincheque.payment.repository.PaymentRepository;
import com.raincheque.repository.TicketRepository;
import com.raincheque.service.QrCodeService.QrTicketClaims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Validates a scanned ticket QR code and checks the ticket in.
 *
 * <p>Order of checks:
 * <ol>
 *   <li>The admin may manage the event ({@link EventAdminAuthorisationService}; 403 otherwise).</li>
 *   <li>The QR payload has a valid HMAC signature ({@link QrCodeService#verifyAndParse}).</li>
 *   <li>The ticket exists and its code and secret match the payload.</li>
 *   <li>The ticket belongs to the scanned event.</li>
 *   <li>Ticket, booking, payment and event status make it eligible.</li>
 *   <li>A conditional update ({@code ACTIVE -> USED}) claims the ticket. Only one concurrent
 *       request can change the row; the others see 0 rows updated and get ALREADY_CHECKED_IN.</li>
 * </ol>
 *
 * <p>Check-in reuses the existing ticket columns: {@code status = USED}, {@code used_at} (server time,
 * UTC) and {@code validated_by} (the admin). Nothing from the request other than the QR text is
 * trusted. The raw payload and ticket secret are never logged.
 */
@Service
@Slf4j
public class TicketCheckInService {

    private final EventAdminAuthorisationService authorisationService;
    private final QrCodeService qrCodeService;
    private final TicketRepository ticketRepository;
    private final PaymentRepository paymentRepository;
    private final Clock clock;

    @Autowired
    public TicketCheckInService(EventAdminAuthorisationService authorisationService,
                                QrCodeService qrCodeService,
                                TicketRepository ticketRepository,
                                PaymentRepository paymentRepository) {
        this(authorisationService, qrCodeService, ticketRepository, paymentRepository, Clock.systemUTC());
    }

    TicketCheckInService(EventAdminAuthorisationService authorisationService,
                         QrCodeService qrCodeService,
                         TicketRepository ticketRepository,
                         PaymentRepository paymentRepository,
                         Clock clock) {
        this.authorisationService = authorisationService;
        this.qrCodeService = qrCodeService;
        this.ticketRepository = ticketRepository;
        this.paymentRepository = paymentRepository;
        this.clock = clock;
    }

    @Transactional
    public TicketScanResponse scan(User admin, Long eventId, String qrPayload) {
        // 403 (AccessDeniedException) unless the admin may manage this event; 404 for ADMIN + unknown event.
        authorisationService.requireManageableEvent(admin, eventId);

        Optional<QrTicketClaims> claims = qrCodeService.verifyAndParse(qrPayload);
        if (claims.isEmpty()) {
            return logged(TicketScanResponse.rejected(TicketScanResult.INVALID_TICKET, eventId), admin, null);
        }

        Ticket ticket = ticketRepository.findByIdWithDetails(claims.get().ticketId())
                .filter(t -> matches(t, claims.get()))
                .orElse(null);
        if (ticket == null) {
            return logged(TicketScanResponse.rejected(TicketScanResult.INVALID_TICKET, eventId), admin, null);
        }

        Booking booking = ticket.getBooking();
        Event ticketEvent = booking.getEvent();
        if (!eventId.equals(ticketEvent.getId())) {
            // Only the printed reference: nothing about the other event or the holder.
            TicketScanResponse wrongEvent = new TicketScanResponse(TicketScanResult.WRONG_EVENT, false,
                    TicketScanResult.WRONG_EVENT.defaultMessage(), eventId, ticket.getTicketCode(),
                    null, null, null, null);
            return logged(wrongEvent, admin, ticket.getId());
        }

        TicketScanResult ineligible = ineligibility(ticket, booking, ticketEvent);
        if (ineligible == TicketScanResult.ALREADY_CHECKED_IN) {
            return logged(details(TicketScanResult.ALREADY_CHECKED_IN, eventId, ticket, toInstant(ticket.getUsedAt())),
                    admin, ticket.getId());
        }
        if (ineligible != null) {
            return logged(summary(ineligible, eventId, ticket), admin, ticket.getId());
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        LocalDateTime usedAt = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        int updated = ticketRepository.markAsUsed(ticket.getId(), admin.getId(), usedAt,
                TicketStatus.USED, TicketStatus.ACTIVE);
        if (updated == 1) {
            return logged(details(TicketScanResult.VALID_CHECKED_IN, eventId, ticket, now), admin, ticket.getId());
        }

        // Another request changed the ticket between our read and the update.
        TicketRepository.CheckInState state = ticketRepository.findCheckInState(ticket.getId()).orElse(null);
        if (state != null && state.getStatus() == TicketStatus.USED) {
            return logged(details(TicketScanResult.ALREADY_CHECKED_IN, eventId, ticket, toInstant(state.getUsedAt())),
                    admin, ticket.getId());
        }
        if (state != null && state.getStatus() == TicketStatus.CANCELLED) {
            return logged(summary(TicketScanResult.CANCELLED, eventId, ticket), admin, ticket.getId());
        }
        return logged(TicketScanResponse.rejected(TicketScanResult.INVALID_TICKET, eventId), admin, ticket.getId());
    }

    /**
     * Existing eligibility rules, most specific rejection first. Returns null if the ticket can be
     * checked in. A booking is paid when it is CONFIRMED (set by the payment flow on SUCCESS);
     * a refund is recorded only on the payment row, so payments are checked too.
     */
    private TicketScanResult ineligibility(Ticket ticket, Booking booking, Event event) {
        TicketStatus ticketStatus = ticket.getStatus();
        if (ticketStatus == TicketStatus.CANCELLED) {
            return TicketScanResult.CANCELLED;
        }
        if (ticketStatus == TicketStatus.EXPIRED || ticketStatus == null) {
            return TicketScanResult.INVALID_TICKET;
        }

        Booking.BookingStatus bookingStatus = booking.getStatus();
        if (bookingStatus == Booking.BookingStatus.REFUNDED || hasRefundedPayment(booking)) {
            return TicketScanResult.REFUNDED;
        }
        if (bookingStatus == Booking.BookingStatus.CANCELLED || bookingStatus == Booking.BookingStatus.FAILED) {
            return TicketScanResult.CANCELLED;
        }
        if (event.getStatus() == Event.EventStatus.CANCELLED) {
            return TicketScanResult.CANCELLED;
        }
        if (bookingStatus != Booking.BookingStatus.CONFIRMED) {
            return TicketScanResult.PAYMENT_NOT_CONFIRMED;
        }

        if (ticketStatus == TicketStatus.USED) {
            return TicketScanResult.ALREADY_CHECKED_IN;
        }
        return null;
    }

    private boolean hasRefundedPayment(Booking booking) {
        return paymentRepository.findByBookingId(booking.getId()).stream()
                .anyMatch(p -> p.getStatus() == PaymentStatus.REFUNDED);
    }

    /** ID came from the signed payload; code and secret must also match the stored ticket. */
    private static boolean matches(Ticket ticket, QrTicketClaims claims) {
        return constantTimeEquals(ticket.getTicketCode(), claims.ticketCode())
                && constantTimeEquals(ticket.getQrSecret(), claims.qrSecret());
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /** Full staff view: the ticket belongs to this event and was or is being admitted. */
    private static TicketScanResponse details(TicketScanResult result, Long eventId, Ticket ticket, Instant checkedInAt) {
        return new TicketScanResponse(result, result.admitted(), result.defaultMessage(), eventId,
                ticket.getTicketCode(),
                ticket.getTicketTier() != null ? ticket.getTicketTier().getName() : null,
                ticket.getSeatNumber(),
                ticket.getBooking().getUser() != null ? ticket.getBooking().getUser().getFullName() : null,
                checkedInAt);
    }

    /** Rejected ticket of this event: reference and type only, no holder name. */
    private static TicketScanResponse summary(TicketScanResult result, Long eventId, Ticket ticket) {
        return new TicketScanResponse(result, false, result.defaultMessage(), eventId,
                ticket.getTicketCode(),
                ticket.getTicketTier() != null ? ticket.getTicketTier().getName() : null,
                null, null, null);
    }

    /** used_at is stored as UTC wall-clock time (no zone in the column). */
    private static Instant toInstant(LocalDateTime usedAt) {
        return usedAt != null ? usedAt.toInstant(ZoneOffset.UTC) : null;
    }

    private static TicketScanResponse logged(TicketScanResponse response, User admin, Long ticketId) {
        if (response.admitted()) {
            log.info("Ticket check-in: result={}, eventId={}, ticketId={}, adminId={}",
                    response.result(), response.eventId(), ticketId, admin.getId());
        } else {
            log.warn("Ticket scan rejected: result={}, eventId={}, ticketId={}, adminId={}",
                    response.result(), response.eventId(), ticketId, admin.getId());
        }
        return response;
    }
}
