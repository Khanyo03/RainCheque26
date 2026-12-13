package com.raincheque.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.dto.EventRequest;
import com.raincheque.entity.Event;
import com.raincheque.entity.EventAdminAssignment;
import com.raincheque.entity.User;
import com.raincheque.entity.Venue;
import com.raincheque.repository.EventAdminAssignmentRepository;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.UserRepository;
import com.raincheque.repository.VenueRepository;
import com.raincheque.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Event-level access for the admin ticket scanner API and event admin assignments
 * (admin-ticket-scanning spec, Phase 1).
 */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
    "management.health.mail.enabled=false"
})
@AutoConfigureMockMvc
class AdminTicketScannerAccessIntegrationTest {

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private VenueRepository venueRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private EventAdminAssignmentRepository assignmentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private User admin;
    private User assignedVenueAdmin;
    private User otherVenueAdmin;
    private User customer;
    private Venue venue;
    private Event event;

    @BeforeEach
    void setUp() {
        admin = user("scanner-admin@test.local", User.Role.ADMIN);
        assignedVenueAdmin = user("scanner-venue-a@test.local", User.Role.VENUE_ADMIN);
        otherVenueAdmin = user("scanner-venue-b@test.local", User.Role.VENUE_ADMIN);
        customer = user("scanner-customer@test.local", User.Role.USER);

        venue = new Venue();
        venue.setName("Scanner Test Venue");
        venue.setAddress("1 Gate St");
        venue.setCity("Cape Town");
        venue.setCountry("South Africa");
        venue.setCapacity(500);
        venue = venueRepository.save(venue);

        event = newEvent("Scanner Access Test Event");
        assignmentRepository.save(new EventAdminAssignment(event, assignedVenueAdmin, admin.getId(), Instant.now()));
    }

    private User user(String email, User.Role role) {
        return userRepository.findByEmail(email).orElseGet(() -> userRepository.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode("password123"))
                .fullName(role.name() + " tester")
                .role(role)
                .emailVerified(true)
                .build()));
    }

    private Event newEvent(String title) {
        Event e = new Event();
        e.setTitle(title);
        e.setVenue(venue);
        e.setStartTime(LocalDateTime.now().plusDays(10));
        e.setEndTime(LocalDateTime.now().plusDays(10).plusHours(3));
        e.setStatus(Event.EventStatus.PUBLISHED);
        return eventRepository.save(e);
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private String scannerUrl(Long eventId) {
        return "/api/v1/admin/events/" + eventId + "/scanner";
    }

    // ---------------- Scanner event access ----------------

    @Test
    @DisplayName("Unauthenticated scanner request returns 401")
    void unauthenticated_returns401() throws Exception {
        mockMvc.perform(get(scannerUrl(event.getId()))).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/scanner/events")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Customer cannot use the scanner API")
    void customer_returns403() throws Exception {
        mockMvc.perform(get(scannerUrl(event.getId())).header("Authorization", bearer(customer)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/scanner/events").header("Authorization", bearer(customer)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Venue admin not assigned to the event gets 403, also for unknown events")
    void unassignedVenueAdmin_returns403() throws Exception {
        mockMvc.perform(get(scannerUrl(event.getId())).header("Authorization", bearer(otherVenueAdmin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied"));
        mockMvc.perform(get(scannerUrl(9_999_999L)).header("Authorization", bearer(otherVenueAdmin)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Assigned venue admin can open the scanner for the event")
    void assignedVenueAdmin_returns200() throws Exception {
        mockMvc.perform(get(scannerUrl(event.getId())).header("Authorization", bearer(assignedVenueAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(event.getId()))
                .andExpect(jsonPath("$.title").value("Scanner Access Test Event"))
                .andExpect(jsonPath("$.venueName").value("Scanner Test Venue"));
    }

    @Test
    @DisplayName("ADMIN can open any event's scanner; unknown event is 404")
    void admin_allEvents() throws Exception {
        mockMvc.perform(get(scannerUrl(event.getId())).header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        mockMvc.perform(get(scannerUrl(9_999_999L)).header("Authorization", bearer(admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Scanner event list contains only events the admin may manage")
    void scannableEvents_scopedPerAdmin() throws Exception {
        int id = event.getId().intValue();
        mockMvc.perform(get("/api/v1/admin/scanner/events").param("size", "100")
                        .header("Authorization", bearer(assignedVenueAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", hasItem(id)));
        mockMvc.perform(get("/api/v1/admin/scanner/events").param("size", "100")
                        .header("Authorization", bearer(otherVenueAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", not(hasItem(id))));
    }

    // ---------------- Assignment management ----------------

    @Test
    @DisplayName("Only ADMIN can manage event admin assignments")
    void assignmentEndpoints_adminOnly() throws Exception {
        String url = "/api/v1/admin/events/" + event.getId() + "/admins";
        String body = "{\"email\":\"scanner-venue-b@test.local\"}";

        for (User caller : new User[]{assignedVenueAdmin, customer}) {
            mockMvc.perform(get(url).header("Authorization", bearer(caller))).andExpect(status().isForbidden());
            mockMvc.perform(post(url).header("Authorization", bearer(caller))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
            mockMvc.perform(delete(url + "/" + assignedVenueAdmin.getId()).header("Authorization", bearer(caller)))
                    .andExpect(status().isForbidden());
        }
        assertThat(assignmentRepository.existsByEventIdAndUserId(event.getId(), otherVenueAdmin.getId())).isFalse();
    }

    @Test
    @DisplayName("ADMIN assigns and unassigns a venue admin, which grants and revokes scanner access")
    void assignAndUnassign_changesAccess() throws Exception {
        String url = "/api/v1/admin/events/" + event.getId() + "/admins";

        mockMvc.perform(post(url).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"scanner-venue-b@test.local\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(otherVenueAdmin.getId()))
                .andExpect(jsonPath("$.role").value("VENUE_ADMIN"));

        // Idempotent
        mockMvc.perform(post(url).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"scanner-venue-b@test.local\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get(url).header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].userId", hasItem(otherVenueAdmin.getId().intValue())));

        mockMvc.perform(get(scannerUrl(event.getId())).header("Authorization", bearer(otherVenueAdmin)))
                .andExpect(status().isOk());

        mockMvc.perform(delete(url + "/" + otherVenueAdmin.getId()).header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get(scannerUrl(event.getId())).header("Authorization", bearer(otherVenueAdmin)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Customers cannot be assigned as event admins; unknown users and events are 404")
    void assign_rejectsInvalidTargets() throws Exception {
        String url = "/api/v1/admin/events/" + event.getId() + "/admins";

        mockMvc.perform(post(url).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"scanner-customer@test.local\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(url).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody-here@test.local\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(url).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/events/9999999/admins").header("Authorization", bearer(admin)))
                .andExpect(status().isNotFound());

        assertThat(assignmentRepository.existsByEventIdAndUserId(event.getId(), customer.getId())).isFalse();
    }

    // ---------------- Creator assignment ----------------

    @Test
    @DisplayName("A venue admin who creates an event is assigned to it, and deleting it removes the assignment")
    void creatorIsAssigned() throws Exception {
        EventRequest request = new EventRequest(
                "Creator Assigned Event", "Description", "Short desc", venue.getId(),
                LocalDateTime.now().plusDays(20), LocalDateTime.now().plusDays(20).plusHours(2),
                "Music", false, null);

        String body = mockMvc.perform(post("/api/v1/admin/events")
                        .header("Authorization", bearer(otherVenueAdmin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long createdId = objectMapper.readTree(body).get("id").asLong();

        assertThat(assignmentRepository.existsByEventIdAndUserId(createdId, otherVenueAdmin.getId())).isTrue();
        mockMvc.perform(get(scannerUrl(createdId)).header("Authorization", bearer(otherVenueAdmin)))
                .andExpect(status().isOk());
        mockMvc.perform(get(scannerUrl(createdId)).header("Authorization", bearer(assignedVenueAdmin)))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/admin/events/" + createdId).header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());
        assertThat(assignmentRepository.existsByEventIdAndUserId(createdId, otherVenueAdmin.getId())).isFalse();
    }

    // ---------------- Legacy check-in endpoint ----------------

    @Test
    @DisplayName("Legacy /tickets/validate is closed to customers and venue admins")
    void legacyValidate_adminOnly() throws Exception {
        String body = "{\"ticketCode\":\"TKT-NOPE\",\"qrData\":\"bm9wZQ==\"}";
        mockMvc.perform(post("/api/v1/tickets/validate").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        for (User caller : new User[]{customer, assignedVenueAdmin}) {
            mockMvc.perform(post("/api/v1/tickets/validate").header("Authorization", bearer(caller))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
    }
}
