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

import java.time.Instant;
import java.util.Map;

import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/v1/admin/events/{eventId}/scanner/summary and GET .../check-ins (admin-ticket-scanning Phase 4).
 */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
    "management.health.mail.enabled=false"
})
@AutoConfigureMockMvc
class AdminAttendanceIntegrationTest {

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
    private TicketTier tier;

    @BeforeEach
    void setUp() {
        fx = new TicketScanFixtures(userRepository, venueRepository, eventRepository, tierRepository,
                bookingRepository, ticketRepository, paymentRepository, passwordEncoder, qrCodeService, jdbcTemplate);
        admin = fx.user("attend-admin@test.local", User.Role.ADMIN, "Attendance Admin");
        doorStaff = fx.user("attend-door@test.local", User.Role.VENUE_ADMIN, "Door Staff");
        otherVenueAdmin = fx.user("attend-other@test.local", User.Role.VENUE_ADMIN, "Other Organiser");
        customer = fx.user("attend-customer@test.local", User.Role.USER, "Thandi Mokoena");

        event = fx.event("Attendance Event");
        tier = fx.tier(event, "General Admission");
        assignmentRepository.save(new EventAdminAssignment(event, doorStaff, admin.getId(), Instant.now()));
    }

    private Ticket ticket(Booking.BookingStatus bookingStatus, TicketStatus ticketStatus) {
        return fx.ticket(fx.booking(customer, event, tier, bookingStatus), tier, ticketStatus);
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private ResultActions summary(User caller, Long eventId) throws Exception {
        return mockMvc.perform(get("/api/v1/admin/events/" + eventId + "/scanner/summary")
                .header("Authorization", bearer(caller)));
    }

    private ResultActions checkIns(User caller, Long eventId, String query) throws Exception {
        return mockMvc.perform(get("/api/v1/admin/events/" + eventId + "/check-ins" + query)
                .header("Authorization", bearer(caller)));
    }

    private void scan(Ticket ticket) throws Exception {
        mockMvc.perform(post("/api/v1/admin/events/" + event.getId() + "/tickets/scan")
                        .header("Authorization", bearer(doorStaff))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("qrPayload", fx.qrPayload(ticket)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("VALID_CHECKED_IN"));
    }

    @Test
    @DisplayName("Counts include only admittable and checked-in tickets of this event, and update after scans")
    void summary_countsFollowScanRules() throws Exception {
        Ticket first = ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE);
        Ticket second = ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE);
        ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE);

        // Excluded: unpaid, cancelled, expired, refunded, and another event's ticket.
        ticket(Booking.BookingStatus.PENDING, TicketStatus.ACTIVE);
        ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.CANCELLED);
        ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.EXPIRED);
        ticket(Booking.BookingStatus.REFUNDED, TicketStatus.ACTIVE);
        Booking refundedPayment = fx.booking(customer, event, tier, Booking.BookingStatus.CONFIRMED);
        fx.payment(refundedPayment, PaymentStatus.REFUNDED);
        fx.ticket(refundedPayment, tier, TicketStatus.ACTIVE);
        Event otherEvent = fx.event("Other Attendance Event");
        TicketTier otherTier = fx.tier(otherEvent, "VIP");
        fx.ticket(fx.booking(customer, otherEvent, otherTier, Booking.BookingStatus.CONFIRMED),
                otherTier, TicketStatus.ACTIVE);

        summary(doorStaff, event.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(event.getId()))
                .andExpect(jsonPath("$.totalEligibleTickets").value(3))
                .andExpect(jsonPath("$.checkedInCount").value(0))
                .andExpect(jsonPath("$.notCheckedInCount").value(3))
                .andExpect(jsonPath("$.checkInPercentage").value(0.0))
                .andExpect(jsonPath("$.generatedAt", notNullValue()));

        scan(first);
        summary(doorStaff, event.getId())
                .andExpect(jsonPath("$.totalEligibleTickets").value(3))
                .andExpect(jsonPath("$.checkedInCount").value(1))
                .andExpect(jsonPath("$.notCheckedInCount").value(2))
                .andExpect(jsonPath("$.checkInPercentage").value(33.3));

        scan(second);
        summary(doorStaff, event.getId())
                .andExpect(jsonPath("$.checkedInCount").value(2))
                .andExpect(jsonPath("$.notCheckedInCount").value(1))
                .andExpect(jsonPath("$.checkInPercentage").value(66.7));
    }

    @Test
    @DisplayName("Empty event reports zeros")
    void summary_emptyEvent() throws Exception {
        summary(admin, event.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEligibleTickets").value(0))
                .andExpect(jsonPath("$.checkInPercentage").value(0.0));
    }

    @Test
    @DisplayName("Check-ins are listed newest first with holder and admin names only")
    void checkIns_newestFirst() throws Exception {
        Ticket first = ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE);
        Ticket second = ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE);
        ticket(Booking.BookingStatus.CONFIRMED, TicketStatus.ACTIVE);
        scan(first);
        scan(second);

        checkIns(doorStaff, event.getId(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].ticketReference").value(second.getTicketCode()))
                .andExpect(jsonPath("$.content[1].ticketReference").value(first.getTicketCode()))
                .andExpect(jsonPath("$.content[0].ticketType").value("General Admission"))
                .andExpect(jsonPath("$.content[0].seatNumber").value("A12"))
                .andExpect(jsonPath("$.content[0].holderName").value("Thandi Mokoena"))
                .andExpect(jsonPath("$.content[0].checkedInBy").value("Door Staff"))
                .andExpect(jsonPath("$.content[0].checkedInAt", notNullValue()))
                .andExpect(jsonPath("$.content[0].email").doesNotExist())
                .andExpect(jsonPath("$.content[0].qrSecret").doesNotExist());

        checkIns(doorStaff, event.getId(), "?page=0&size=1")
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].ticketReference").value(second.getTicketCode()));

        checkIns(doorStaff, event.getId(), "?size=5000")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    @DisplayName("Summary and check-ins: 401 without a token")
    void unauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/admin/events/" + event.getId() + "/scanner/summary"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/events/" + event.getId() + "/check-ins"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Summary and check-ins: 403 for customers and unassigned venue admins")
    void forbidden() throws Exception {
        for (User caller : new User[]{customer, otherVenueAdmin}) {
            summary(caller, event.getId()).andExpect(status().isForbidden());
            checkIns(caller, event.getId(), "").andExpect(status().isForbidden());
        }
        summary(otherVenueAdmin, 9_999_999L).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADMIN sees any event; unknown event is 404")
    void adminAccess() throws Exception {
        summary(admin, event.getId()).andExpect(status().isOk());
        checkIns(admin, event.getId(), "").andExpect(status().isOk());
        summary(admin, 9_999_999L).andExpect(status().isNotFound());
        checkIns(admin, 9_999_999L, "").andExpect(status().isNotFound());
    }
}
