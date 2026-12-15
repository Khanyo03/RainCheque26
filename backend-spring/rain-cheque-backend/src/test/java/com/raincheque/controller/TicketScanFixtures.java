package com.raincheque.controller;

import com.raincheque.entity.Booking;
import com.raincheque.entity.Event;
import com.raincheque.entity.Ticket;
import com.raincheque.entity.TicketStatus;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.User;
import com.raincheque.entity.Venue;
import com.raincheque.payment.PaymentProviderType;
import com.raincheque.payment.PaymentStatus;
import com.raincheque.payment.entity.Payment;
import com.raincheque.payment.repository.PaymentRepository;
import com.raincheque.repository.BookingRepository;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.TicketRepository;
import com.raincheque.repository.TicketTierRepository;
import com.raincheque.repository.UserRepository;
import com.raincheque.repository.VenueRepository;
import com.raincheque.service.QrCodeService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/** Builds events, bookings and tickets for scan tests, and reads check-in state with plain JDBC. */
final class TicketScanFixtures {

    private final UserRepository users;
    private final VenueRepository venues;
    private final EventRepository events;
    private final TicketTierRepository tiers;
    private final BookingRepository bookings;
    private final TicketRepository tickets;
    private final PaymentRepository payments;
    private final PasswordEncoder passwordEncoder;
    private final QrCodeService qrCodeService;
    private final JdbcTemplate jdbc;

    TicketScanFixtures(UserRepository users, VenueRepository venues, EventRepository events,
                       TicketTierRepository tiers, BookingRepository bookings, TicketRepository tickets,
                       PaymentRepository payments, PasswordEncoder passwordEncoder,
                       QrCodeService qrCodeService, JdbcTemplate jdbc) {
        this.users = users;
        this.venues = venues;
        this.events = events;
        this.tiers = tiers;
        this.bookings = bookings;
        this.tickets = tickets;
        this.payments = payments;
        this.passwordEncoder = passwordEncoder;
        this.qrCodeService = qrCodeService;
        this.jdbc = jdbc;
    }

    User user(String email, User.Role role, String fullName) {
        return users.findByEmail(email).orElseGet(() -> users.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode("password123"))
                .fullName(fullName)
                .role(role)
                .emailVerified(true)
                .build()));
    }

    Event event(String title) {
        Venue venue = new Venue();
        venue.setName("Scan Venue " + title);
        venue.setAddress("1 Gate St");
        venue.setCity("Cape Town");
        venue.setCountry("South Africa");
        venue.setCapacity(500);
        venue = venues.save(venue);

        Event event = new Event();
        event.setTitle(title);
        event.setVenue(venue);
        event.setStartTime(LocalDateTime.now().plusDays(5));
        event.setEndTime(LocalDateTime.now().plusDays(5).plusHours(4));
        event.setStatus(Event.EventStatus.PUBLISHED);
        return events.save(event);
    }

    TicketTier tier(Event event, String name) {
        TicketTier tier = new TicketTier();
        tier.setEvent(event);
        tier.setName(name);
        tier.setPrice(new BigDecimal("150.00"));
        tier.setTotalQuantity(100);
        tier.setRemainingQuantity(100);
        return tiers.save(tier);
    }

    Booking booking(User holder, Event event, TicketTier tier, Booking.BookingStatus status) {
        Booking booking = new Booking();
        booking.setUser(holder);
        booking.setEvent(event);
        booking.setTicketTier(tier);
        booking.setStatus(status);
        booking.setQuantity(1);
        booking.setTotalAmount(tier.getPrice());
        return bookings.save(booking);
    }

    Ticket ticket(Booking booking, TicketTier tier, TicketStatus status) {
        Ticket ticket = new Ticket();
        ticket.setBooking(booking);
        ticket.setTicketTier(tier);
        ticket.setPricePaid(tier.getPrice());
        ticket.setStatus(status);
        ticket.setTicketCode("TKT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
        ticket.setQrSecret(UUID.randomUUID().toString());
        ticket.setSeatNumber("A12");
        return tickets.save(ticket);
    }

    Payment payment(Booking booking, PaymentStatus status) {
        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setProvider(PaymentProviderType.PAYSTACK);
        payment.setProviderReference("ref-" + UUID.randomUUID());
        payment.setStatus(status);
        payment.setAmount(booking.getTotalAmount());
        payment.setCurrency("ZAR");
        return payments.save(payment);
    }

    /** The QR text printed on the ticket PDF. */
    String qrPayload(Ticket ticket) {
        return qrCodeService.generateTicketVerificationData(ticket.getId(), ticket.getTicketCode(), ticket.getQrSecret());
    }

    String signedPayload(long ticketId, String ticketCode, String qrSecret) {
        return qrCodeService.generateTicketVerificationData(ticketId, ticketCode, qrSecret);
    }

    /** status, used_at and validated_by straight from the tickets table. */
    Map<String, Object> checkInRow(Ticket ticket) {
        return jdbc.queryForMap("SELECT status, used_at, validated_by FROM tickets WHERE id = ?", ticket.getId());
    }

    /** SQL update so the detached event (with no tiers loaded) is not merged over its tiers. */
    void setEventStatus(Event event, Event.EventStatus status) {
        jdbc.update("UPDATE events SET status = ? WHERE id = ?", status.name(), event.getId());
    }
}
