package com.raincheque.repository;

import com.raincheque.entity.Booking;
import com.raincheque.entity.Ticket;
import com.raincheque.entity.TicketStatus; // assuming you have an enum for status
import com.raincheque.payment.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TicketRepository extends JpaRepository<Ticket, Long> {

    Optional<Ticket> findByTicketCode(String ticketCode);

    List<Ticket> findByBookingId(Long bookingId);

    @Query("SELECT t FROM Ticket t WHERE t.booking.user.id = :userId")
    List<Ticket> findByUserId(@Param("userId") Long userId);

    @Query("SELECT t FROM Ticket t WHERE t.booking.event.id = :eventId")
    List<Ticket> findByEventId(@Param("eventId") Long eventId);

    /** Ticket with booking, booking holder, event and tier loaded, for scan validation. */
    @Query("SELECT t FROM Ticket t JOIN FETCH t.booking b JOIN FETCH b.event JOIN FETCH b.user " +
           "JOIN FETCH t.ticketTier WHERE t.id = :ticketId")
    Optional<Ticket> findByIdWithDetails(@Param("ticketId") Long ticketId);

    /** Current status and check-in time read straight from the database (not the persistence context). */
    @Query("SELECT t.status AS status, t.usedAt AS usedAt FROM Ticket t WHERE t.id = :ticketId")
    Optional<CheckInState> findCheckInState(@Param("ticketId") Long ticketId);

    interface CheckInState {
        TicketStatus getStatus();
        LocalDateTime getUsedAt();
    }

    @Query("SELECT COUNT(t) FROM Ticket t WHERE t.booking.event.id = :eventId AND t.status = :status")
    Long countTicketsByEventAndStatus(@Param("eventId") Long eventId,
                                      @Param("status") TicketStatus status);

    /**
     * Tickets for the event that can still be checked in, using the same rules as the scan
     * endpoint: ticket ACTIVE, booking in the given (confirmed) status, and no refunded payment.
     */
    @Query("SELECT COUNT(t) FROM Ticket t WHERE t.booking.event.id = :eventId AND t.status = :activeStatus " +
           "AND t.booking.status = :confirmedStatus AND NOT EXISTS (" +
           "SELECT p.id FROM Payment p WHERE p.booking = t.booking AND p.status = :refundedStatus)")
    long countAdmittable(@Param("eventId") Long eventId,
                         @Param("activeStatus") TicketStatus activeStatus,
                         @Param("confirmedStatus") Booking.BookingStatus confirmedStatus,
                         @Param("refundedStatus") PaymentStatus refundedStatus);

    /** Checked-in tickets for the event, newest first, with tier, holder and admin loaded. */
    @Query(value = "SELECT t FROM Ticket t JOIN FETCH t.ticketTier JOIN FETCH t.booking b JOIN FETCH b.user " +
                   "LEFT JOIN FETCH t.validatedBy WHERE b.event.id = :eventId AND t.status = :usedStatus " +
                   "ORDER BY t.usedAt DESC, t.id DESC",
           countQuery = "SELECT COUNT(t) FROM Ticket t WHERE t.booking.event.id = :eventId AND t.status = :usedStatus")
    Page<Ticket> findCheckIns(@Param("eventId") Long eventId,
                              @Param("usedStatus") TicketStatus usedStatus,
                              Pageable pageable);

    @Transactional
    @Modifying
    @Query("UPDATE Ticket t SET t.status = :newStatus, t.usedAt = :usedAt, t.validatedBy.id = :validatorId " +
           "WHERE t.id = :ticketId AND t.status = :expectedStatus")
    int markAsUsed(@Param("ticketId") Long ticketId,
                   @Param("validatorId") Long validatorId,
                   @Param("usedAt") LocalDateTime usedAt,
                   @Param("newStatus") TicketStatus newStatus,
                   @Param("expectedStatus") TicketStatus expectedStatus);

}
