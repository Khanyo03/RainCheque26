package com.raincheque.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.entity.Booking;
import com.raincheque.entity.Event;
import com.raincheque.entity.EventAdminAssignment;
import com.raincheque.entity.Ticket;
import com.raincheque.entity.TicketStatus;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.User;
import com.raincheque.payment.PaymentStatus;
import com.raincheque.payment.repository.PaymentRepository;
import com.raincheque.repository.BookingRepository;
import com.raincheque.repository.EventAdminAssignmentRepository;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.TicketRepository;
import com.raincheque.repository.TicketTierRepository;
import com.raincheque.repository.UserRepository;
import com.raincheque.repository.VenueRepository;
import com.raincheque.security.JwtService;
import com.raincheque.service.QrCodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/v1/admin/events/{eventId}/tickets/scan (admin-ticket-scanning spec, Phase 2).
 */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
    "management.health.mail.enabled=false"
})
@AutoConfigureMockMvc
class AdminTicketScanIntegrationTest {

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private EventAdminAssignmentRepository assignmentRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private VenueRepository venueRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTierRepository tierRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private QrCodeService qrCodeService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private TicketScanFixtures fx;
    private User admin;
    private User doorStaff;
    private User otherVenueAdmin;
    private User customer;
    private Event event;
    private Event otherEvent;
    private TicketTier tier;

    @BeforeEach
    void setUp() {
        fx = new TicketScanFixtures(userRepository, venueRepository, eventRepository, tierRepository,
                bookingRepository, ticketRepository, paymentRepository, passwordEncoder, qrCodeService, jdbcTemplate);
        admin = fx.user("scan-admin@test.local", User.Role.ADMIN, "Scan Admin");
        doorStaff = fx.user("scan-door@test.local", User.Role.VENUE_ADMIN, "Door Staff");
        otherVenueAdmin = fx.user("scan-other@test.local", User.Role.VENUE_ADMIN, "Other Organiser");
        customer = fx.user("scan-customer@test.local", User.Role.USER, "Thandi Mokoena");

        event = fx.event("Scan Test Event");
        otherEvent = fx.event("Other Scan Event");
        tier = fx.tier(event, "General Admission");
        assignmentRepository.save(new EventAdminAssignment(event, doorStaff, admin.getId(), Instant.now()));
    }

    private Ticket confirmedTicket() {
        Booking booking = fx.booking(customer, event, tier, Booking.BookingStatus.CONFIRMED);
        return fx.ticket(booking, tier, TicketStatus.ACTIVE);
    }

    private ResultActions scan(User caller, Long eventId, String payload) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/events/" + eventId + "/tickets/scan")
                .header("Authorization", "Bearer " + jwtService.generateToken(caller))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("qrPayload", payload))));
    }

    private void assertNotCheckedIn(Ticket ticket) {
        Map<String, Object> row = fx.checkInRow(ticket);
        assertThat(row.get("STATUS")).isEqualTo("ACTIVE");
        assertThat(row.get("USED_AT")).isNull();
        assertThat(row.get("VALIDATED_BY")).isNull();
    }

    // ---------------- Accepted ----------------

    @Test
    @DisplayName("Valid ticket is checked in once; the admin and server time are recorded")
    void validTicket_checkedIn() throws Exception {
        Ticket ticket = confirmedTicket();
        Instant before = Instant.now().minusSeconds(1);

        scan(doorStaff, event.getId(), fx.qrPayload(ticket))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"))
                .andExpect(jsonPath("$.admitted").value(true))
                .andExpect(jsonPath("$.eventId").value(event.getId()))
                .andExpect(jsonPath("$.ticketReference").value(ticket.getTicketCode()))
                .andExpect(jsonPath("$.ticketType").value("General Admission"))
                .andExpect(jsonPath("$.seatNumber").value("A12"))
                .andExpect(jsonPath("$.holderName").value("Thandi Mokoena"))
                .andExpect(jsonPath("$.checkedInAt", notNullValue()))
                .andExpect(jsonPath("$.email").doesNotExist());

        Map<String, Object> row = fx.checkInRow(ticket);
        assertThat(row.get("STATUS")).isEqualTo("USED");
        assertThat(((Number) row.get("VALIDATED_BY")).longValue()).isEqualTo(doorStaff.getId());
        Instant usedAtUtc = ((java.sql.Timestamp) row.get("USED_AT")).toLocalDateTime()
                .toInstant(java.time.ZoneOffset.UTC);
        assertThat(usedAtUtc).isBetween(before, Instant.now().plusSeconds(1));
    }

    @Test
    @DisplayName("Second scan returns ALREADY_CHECKED_IN and keeps the first check-in")
    void duplicateScan_alreadyCheckedIn() throws Exception {
        Ticket ticket = confirmedTicket();
        String payload = fx.qrPayload(ticket);

        String first = scan(doorStaff, event.getId(), payload)
                .andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"))
                .andReturn().getResponse().getContentAsString();
        String firstCheckedInAt = objectMapper.readTree(first).get("checkedInAt").asText();

        scan(admin, event.getId(), payload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("ALREADY_CHECKED_IN"))
                .andExpect(jsonPath("$.admitted").value(false))
                .andExpect(jsonPath("$.checkedInAt").value(firstCheckedInAt))
                .andExpect(jsonPath("$.ticketReference").value(ticket.getTicketCode()));

        assertThat(((Number) fx.checkInRow(ticket).get("VALIDATED_BY")).longValue()).isEqualTo(doorStaff.getId());
    }

    @Test
    @DisplayName("A newly downloaded PDF (new timestamp in the QR) still scans, and still only once")
    void reissuedQr_sameTicket() throws Exception {
        Ticket ticket = confirmedTicket();
        String firstPdf = fx.qrPayload(ticket);
        Thread.sleep(5);
        String secondPdf = fx.qrPayload(ticket);
        assertThat(secondPdf).isNotEqualTo(firstPdf);

        scan(doorStaff, event.getId(), secondPdf).andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"));
        scan(doorStaff, event.getId(), firstPdf).andExpect(jsonPath("$.result").value("ALREADY_CHECKED_IN"));
    }

    @Test
    @DisplayName("Server ignores client-supplied status, time and admin fields")
    void clientFieldsIgnored() throws Exception {
        Ticket ticket = confirmedTicket();
        String body = objectMapper.writeValueAsString(Map.of(
                "qrPayload", fx.qrPayload(ticket),
                "result", "VALID_CHECKED_IN",
                "checkedInAt", "2001-01-01T00:00:00Z",
                "validatedBy", otherVenueAdmin.getId(),
                "status", "ACTIVE"));

        mockMvc.perform(post("/api/v1/admin/events/" + event.getId() + "/tickets/scan")
                        .header("Authorization", "Bearer " + jwtService.generateToken(doorStaff))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"));

        Map<String, Object> row = fx.checkInRow(ticket);
        assertThat(((Number) row.get("VALIDATED_BY")).longValue()).isEqualTo(doorStaff.getId());
        assertThat(((java.sql.Timestamp) row.get("USED_AT")).toInstant())
                .isAfter(Instant.now().minus(1, ChronoUnit.DAYS));
    }

    // ---------------- Rejected: authenticity ----------------

    @Test
    @DisplayName("Malformed, tampered and unknown QR codes are INVALID_TICKET")
    void invalidPayloads() throws Exception {
        Ticket ticket = confirmedTicket();
        String raw = new String(Base64.getDecoder().decode(fx.qrPayload(ticket)), StandardCharsets.UTF_8);
        String tampered = Base64.getEncoder().encodeToString(
                raw.replace(ticket.getTicketCode(), "TKT-FORGED00000").getBytes(StandardCharsets.UTF_8));

        String[] payloads = {
                "hello world",
                "https://example.com/tickets/" + ticket.getId(),
                tampered,
                String.valueOf(ticket.getId()),
                fx.signedPayload(9_999_999L, ticket.getTicketCode(), ticket.getQrSecret()),
                fx.signedPayload(ticket.getId(), ticket.getTicketCode(), "wrong-secret"),
                fx.signedPayload(ticket.getId(), "TKT-OTHERCODE00", ticket.getQrSecret())
        };
        for (String payload : payloads) {
            scan(doorStaff, event.getId(), payload)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result").value("INVALID_TICKET"))
                    .andExpect(jsonPath("$.admitted").value(false))
                    .andExpect(jsonPath("$.ticketReference").doesNotExist())
                    .andExpect(jsonPath("$.holderName").doesNotExist());
        }
        assertNotCheckedIn(ticket);
    }

    @Test
    @DisplayName("Blank or oversized payloads are 400")
    void badRequests() throws Exception {
        scan(doorStaff, event.getId(), "   ").andExpect(status().isBadRequest());
        scan(doorStaff, event.getId(), "A".repeat(3000)).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/admin/events/" + event.getId() + "/tickets/scan")
                        .header("Authorization", "Bearer " + jwtService.generateToken(doorStaff))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ---------------- Rejected: event and eligibility ----------------

    @Test
    @DisplayName("Ticket for another event is WRONG_EVENT and is not checked in")
    void wrongEvent() throws Exception {
        TicketTier otherTier = fx.tier(otherEvent, "VIP");
        Ticket otherTicket = fx.ticket(fx.booking(customer, otherEvent, otherTier, Booking.BookingStatus.CONFIRMED),
                otherTier, TicketStatus.ACTIVE);

        scan(doorStaff, event.getId(), fx.qrPayload(otherTicket))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("WRONG_EVENT"))
                .andExpect(jsonPath("$.admitted").value(false))
                .andExpect(jsonPath("$.ticketReference").value(otherTicket.getTicketCode()))
                .andExpect(jsonPath("$.holderName").doesNotExist())
                .andExpect(jsonPath("$.ticketType").doesNotExist());

        assertNotCheckedIn(otherTicket);
    }

    @Test
    @DisplayName("Ticket, booking, payment and event status rules map to result codes")
    void eligibilityRules() throws Exception {
        expectRejected(Booking.BookingStatus.CONFIRMED, TicketStatus.CANCELLED, null, "CANCELLED");
        expectRejected(Booking.BookingStatus.CONFIRMED, TicketStatus.EXPIRED, null, "INVALID_TICKET");
        expectRejected(Booking.BookingStatus.PENDING, TicketStatus.ACTIVE, null, "PAYMENT_NOT_CONFIRMED");
        expectRejected(Booking.BookingStatus.FAILED, TicketStatus.ACTIVE, null, "CANCELLED");
        expectRejected(Booking.BookingStatus.CANCELLED, TicketStatus.ACTIVE, null, "CANCELLED");
        expectRejected(Booking.BookingStatus.REFUNDED, TicketStatus.ACTIVE, null, "REFUNDED");
        // Refunds only change the payment row today; the booking stays CONFIRMED.
        expectRejected(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE, PaymentStatus.REFUNDED, "REFUNDED");
    }

    private void expectRejected(Booking.BookingStatus bookingStatus, TicketStatus ticketStatus,
                                PaymentStatus paymentStatus, String expected) throws Exception {
        Booking booking = fx.booking(customer, event, tier, bookingStatus);
        if (paymentStatus != null) {
            fx.payment(booking, PaymentStatus.SUCCESS);
            fx.payment(booking, paymentStatus);
        }
        Ticket ticket = fx.ticket(booking, tier, ticketStatus);

        scan(doorStaff, event.getId(), fx.qrPayload(ticket))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(expected))
                .andExpect(jsonPath("$.admitted").value(false))
                .andExpect(jsonPath("$.holderName").doesNotExist());

        assertThat(fx.checkInRow(ticket).get("STATUS")).isEqualTo(ticketStatus.name());
        assertThat(fx.checkInRow(ticket).get("VALIDATED_BY")).isNull();
    }

    @Test
    @DisplayName("Successful payment row does not block check-in")
    void successfulPayment_allowed() throws Exception {
        Booking booking = fx.booking(customer, event, tier, Booking.BookingStatus.CONFIRMED);
        fx.payment(booking, PaymentStatus.SUCCESS);
        Ticket ticket = fx.ticket(booking, tier, TicketStatus.ACTIVE);

        scan(doorStaff, event.getId(), fx.qrPayload(ticket))
                .andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"));
    }

    @Test
    @DisplayName("Tickets for a cancelled event are CANCELLED")
    void cancelledEvent() throws Exception {
        Ticket ticket = confirmedTicket();
        fx.setEventStatus(event, Event.EventStatus.CANCELLED);

        scan(doorStaff, event.getId(), fx.qrPayload(ticket))
                .andExpect(jsonPath("$.result").value("CANCELLED"));
        assertNotCheckedIn(ticket);
    }

    // ---------------- Access ----------------

    @Test
    @DisplayName("Unauthenticated scan is 401")
    void unauthenticated() throws Exception {
        Ticket ticket = confirmedTicket();
        mockMvc.perform(post("/api/v1/admin/events/" + event.getId() + "/tickets/scan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("qrPayload", fx.qrPayload(ticket)))))
                .andExpect(status().isUnauthorized());
        assertNotCheckedIn(ticket);
    }

    @Test
    @DisplayName("Customer cannot scan, not even their own ticket")
    void customerForbidden() throws Exception {
        Ticket ticket = confirmedTicket();
        scan(customer, event.getId(), fx.qrPayload(ticket)).andExpect(status().isForbidden());
        assertNotCheckedIn(ticket);
    }

    @Test
    @DisplayName("Venue admin not assigned to the event cannot scan for it")
    void unassignedVenueAdminForbidden() throws Exception {
        Ticket ticket = confirmedTicket();
        scan(otherVenueAdmin, event.getId(), fx.qrPayload(ticket))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied"));
        assertNotCheckedIn(ticket);
    }

    @Test
    @DisplayName("Admin of another event cannot check in this event's ticket by scanning it against their event")
    void otherEventAdmin_wrongEvent() throws Exception {
        assignmentRepository.save(new EventAdminAssignment(otherEvent, otherVenueAdmin, admin.getId(), Instant.now()));
        Ticket ticket = confirmedTicket();

        scan(otherVenueAdmin, otherEvent.getId(), fx.qrPayload(ticket))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("WRONG_EVENT"));
        assertNotCheckedIn(ticket);
    }

    @Test
    @DisplayName("Admin may scan any event; unknown event is 404")
    void adminAnyEvent() throws Exception {
        Ticket ticket = confirmedTicket();
        scan(admin, event.getId(), fx.qrPayload(ticket)).andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"));
        scan(admin, 9_999_999L, fx.qrPayload(ticket)).andExpect(status().isNotFound());
    }

    // ---------------- Legacy endpoint ----------------

    @Test
    @DisplayName("Legacy /tickets/validate only checks in the ticket the QR was issued for")
    void legacyValidate_bindsQrToTicket() throws Exception {
        Ticket scanned = confirmedTicket();
        Ticket other = confirmedTicket();
        String token = "Bearer " + jwtService.generateToken(admin);

        mockMvc.perform(post("/api/v1/tickets/validate")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "ticketCode", other.getTicketCode(), "qrData", fx.qrPayload(scanned)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.valid").value(false));
        assertNotCheckedIn(other);

        mockMvc.perform(post("/api/v1/tickets/validate")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "ticketCode", scanned.getTicketCode(), "qrData", fx.qrPayload(scanned)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
        assertThat(fx.checkInRow(scanned).get("STATUS")).isEqualTo("USED");
    }
}
