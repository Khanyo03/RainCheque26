package com.raincheque.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.entity.Event;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.User;
import com.raincheque.entity.Venue;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.UserRepository;
import com.raincheque.repository.VenueRepository;
import com.raincheque.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Privacy review F-1..F-3 and venue-contact contract for the public /api/v1/events endpoints,
 * plus the admin /api/v1/admin/events/{id} draft access.
 */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
        "management.health.mail.enabled=false"
})
@AutoConfigureMockMvc
class PublicEventPrivacyIntegrationTest {

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EventRepository eventRepository;
    @Autowired private VenueRepository venueRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private Venue venue;
    private String marker;

    @BeforeEach
    void setUp() {
        marker = "privtest" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Venue v = new Venue();
        v.setName("Privacy Venue " + marker);
        v.setAddress("1 Private Rd");
        v.setCity("Cape Town");
        v.setCountry("ZA");
        v.setCapacity(500);
        v.setContactEmail("secret-" + marker + "@venue.example");
        v.setContactPhone("+27000000000");
        venue = venueRepository.save(v);
    }

    private Event saveEvent(Event.EventStatus status, int total, int remaining) {
        Event e = new Event();
        e.setTitle("Event " + marker + " " + status);
        e.setDescription("desc " + marker);
        e.setVenue(venue);
        e.setStartTime(LocalDateTime.now().plusDays(10));
        e.setEndTime(LocalDateTime.now().plusDays(10).plusHours(3));
        e.setCategory("Music");
        e.setStatus(status);
        TicketTier t = new TicketTier();
        t.setEvent(e);
        t.setName("General");
        t.setPrice(new BigDecimal("100.00"));
        t.setTotalQuantity(total);
        t.setRemainingQuantity(remaining);
        t.setIsActive(true);
        List<TicketTier> tiers = new ArrayList<>();
        tiers.add(t);
        e.setTicketTiers(tiers);
        return eventRepository.save(e);
    }

    private String token(String email, User.Role role) {
        User user = userRepository.findByEmail(email).orElseGet(() -> userRepository.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode("password123"))
                .fullName("Privacy " + role)
                .role(role)
                .emailVerified(true)
                .build()));
        return jwtService.generateToken(user);
    }

    @ParameterizedTest
    @EnumSource(value = Event.EventStatus.class, names = {"DRAFT", "CANCELLED", "COMPLETED"})
    @DisplayName("public GET {id} for non-published -> 404 with the same body as an unknown id")
    void nonPublishedIsIndistinguishableFromUnknown(Event.EventStatus status) throws Exception {
        Event hidden = saveEvent(status, 100, 50);
        long unknownId = hidden.getId() + 1_000_000L;

        JsonNode hiddenBody = objectMapper.readTree(mockMvc.perform(get("/api/v1/events/" + hidden.getId()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
        JsonNode unknownBody = objectMapper.readTree(mockMvc.perform(get("/api/v1/events/" + unknownId))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());

        // Same fields, same error/status; the message differs only by the id the caller supplied.
        assertThat(hiddenBody.get("status")).isEqualTo(unknownBody.get("status"));
        assertThat(hiddenBody.get("error")).isEqualTo(unknownBody.get("error"));
        assertThat(hiddenBody.get("message").asText().replace(String.valueOf(hidden.getId()), "{id}"))
                .isEqualTo(unknownBody.get("message").asText().replace(String.valueOf(unknownId), "{id}"));
        List<String> hiddenKeys = new ArrayList<>();
        hiddenBody.fieldNames().forEachRemaining(hiddenKeys::add);
        List<String> unknownKeys = new ArrayList<>();
        unknownBody.fieldNames().forEachRemaining(unknownKeys::add);
        assertThat(hiddenKeys).isEqualTo(unknownKeys);
    }

    @Test
    @DisplayName("public search returns PUBLISHED events only")
    void searchExcludesNonPublished() throws Exception {
        Event published = saveEvent(Event.EventStatus.PUBLISHED, 100, 50);
        saveEvent(Event.EventStatus.DRAFT, 100, 50);
        saveEvent(Event.EventStatus.CANCELLED, 100, 50);
        saveEvent(Event.EventStatus.COMPLETED, 100, 50);

        JsonNode body = objectMapper.readTree(mockMvc.perform(get("/api/v1/events/search")
                        .param("q", marker).param("size", "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        List<Long> ids = new ArrayList<>();
        body.get("content").forEach(n -> ids.add(n.get("id").asLong()));
        assertThat(ids).containsExactly(published.getId());
        body.get("content").forEach(n -> assertThat(n.get("status").asText()).isEqualTo("PUBLISHED"));
    }

    @Test
    @DisplayName("public JSON has availability and no counts or venue contact")
    void publicJsonHasNoCountsOrVenueContact() throws Exception {
        Event published = saveEvent(Event.EventStatus.PUBLISHED, 100, 3);

        String json = mockMvc.perform(get("/api/v1/events/" + published.getId()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(json).doesNotContain("remainingQuantity", "totalQuantity", "totalAvailableTickets",
                "contactEmail", "contactPhone", "secret-" + marker, "+27000000000");
        JsonNode tier = objectMapper.readTree(json).get("ticketTiers").get(0);
        assertThat(tier.get("availability").asText()).isEqualTo("FEW_LEFT");

        // Listing and search use the same public mapping.
        String search = mockMvc.perform(get("/api/v1/events/search").param("q", marker))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(search).doesNotContain("remainingQuantity", "totalQuantity", "contactEmail", "contactPhone");
        String listing = mockMvc.perform(get("/api/v1/events").param("size", "100"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(listing).doesNotContain("remainingQuantity", "totalQuantity", "contactEmail", "contactPhone");
    }

    @Test
    @DisplayName("admin GET {id} returns a DRAFT with exact counts")
    void adminGetsDraftWithCounts() throws Exception {
        Event draft = saveEvent(Event.EventStatus.DRAFT, 100, 42);
        String admin = token("admin@raincheque.com", User.Role.ADMIN);

        JsonNode body = objectMapper.readTree(mockMvc.perform(get("/api/v1/admin/events/" + draft.getId())
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(body.get("status").asText()).isEqualTo("DRAFT");
        JsonNode tier = body.get("ticketTiers").get(0);
        assertThat(tier.get("remainingQuantity").asInt()).isEqualTo(42);
        assertThat(tier.get("totalQuantity").asInt()).isEqualTo(100);
    }

    @Test
    @DisplayName("admin GET {id}: 401 without token, 403 for a regular user")
    void adminGetIsSecured() throws Exception {
        Event draft = saveEvent(Event.EventStatus.DRAFT, 100, 42);
        mockMvc.perform(get("/api/v1/admin/events/" + draft.getId()))
                .andExpect(status().isUnauthorized());
        String user = token("user@example.com", User.Role.USER);
        mockMvc.perform(get("/api/v1/admin/events/" + draft.getId())
                        .header("Authorization", "Bearer " + user))
                .andExpect(status().isForbidden());
    }
}
