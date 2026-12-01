package com.raincheque.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.raincheque.entity.Event;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.Venue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class EventLifecycleOutboxWriterTest {

    private OutboxEventRepository repository;
    private ObjectMapper mapper;
    private EventLifecycleOutboxWriter writer;

    @BeforeEach
    void setUp() {
        repository = mock(OutboxEventRepository.class);
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        writer = new EventLifecycleOutboxWriter(repository, new EventLifecycleMessageValidator(), mapper,
                "Africa/Johannesburg");
    }

    private static Venue venue() {
        Venue v = new Venue();
        v.setId(5L);
        v.setName("Grand Arena");
        v.setAddress("1 Main Road");
        v.setCity("Cape Town");
        v.setCountry("South Africa");
        v.setCapacity(5000);
        v.setLatitude(-33.9249);
        v.setLongitude(18.4241);
        v.setContactEmail("private-contact@example.com");
        v.setContactPhone("0820000000");
        return v;
    }

    private static TicketTier tier(String price, boolean active) {
        TicketTier t = new TicketTier();
        t.setName("SecretTierName");
        t.setPrice(new BigDecimal(price));
        t.setTotalQuantity(98765);
        t.setRemainingQuantity(87654);
        t.setIsActive(active);
        return t;
    }

    private static Event event() {
        Event e = new Event();
        e.setId(42L);
        e.setTitle("Summer Fest");
        e.setCategory("Music");
        e.setStatus(Event.EventStatus.PUBLISHED);
        e.setVersion(3L);
        e.setVenue(venue());
        e.setStartTime(LocalDateTime.of(2026, 12, 20, 18, 0));
        e.setEndTime(LocalDateTime.of(2026, 12, 20, 21, 0));
        e.setTicketTiers(new ArrayList<>(List.of(tier("250.00", true), tier("120.50", true), tier("10.00", false))));
        return e;
    }

    private OutboxEvent capture() {
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private JsonNode json(OutboxEvent row) throws Exception {
        return mapper.readTree(row.getPayload());
    }

    @Test
    void savesRowWithEnvelopeFields() {
        writer.record(event(), EventLifecycleType.EVENT_PUBLISHED);

        OutboxEvent row = capture();
        assertThat(row.getAggregateId()).isEqualTo(42L);
        assertThat(row.getEventType()).isEqualTo("EVENT_PUBLISHED");
        assertThat(row.getEventVersion()).isEqualTo(3L);
        assertThat(row.getMessageId()).isNotNull();
        assertThat(row.getOccurredAt()).isNotNull();
        assertThat(row.getPublishedAt()).isNull();
        assertThat(row.getAttempts()).isZero();
    }

    @Test
    void joinsAddressAndCopiesCoordinates() throws Exception {
        writer.record(event(), EventLifecycleType.EVENT_PUBLISHED);

        JsonNode payload = json(capture()).get("payload");
        assertThat(payload.get("address").asText()).isEqualTo("1 Main Road, Cape Town, South Africa");
        assertThat(payload.get("latitude").asDouble()).isEqualTo(-33.9249);
        assertThat(payload.get("longitude").asDouble()).isEqualTo(18.4241);
        assertThat(payload.get("venueName").asText()).isEqualTo("Grand Arena");
    }

    @Test
    void addressSkipsBlankParts() throws Exception {
        Event e = event();
        e.getVenue().setAddress("  ");
        e.getVenue().setCountry("");
        writer.record(e, EventLifecycleType.EVENT_UPDATED);

        assertThat(json(capture()).get("payload").get("address").asText()).isEqualTo("Cape Town");
    }

    @Test
    void noVenueGivesNullAddressAndCoordinates() throws Exception {
        Event e = event();
        e.setVenue(null);
        writer.record(e, EventLifecycleType.EVENT_UPDATED);

        JsonNode payload = json(capture()).get("payload");
        assertThat(payload.get("address").isNull()).isTrue();
        assertThat(payload.get("latitude").isNull()).isTrue();
        assertThat(payload.get("longitude").isNull()).isTrue();
        assertThat(payload.get("venueName").isNull()).isTrue();
    }

    @Test
    void ticketPriceIsMinimumActiveTier() throws Exception {
        writer.record(event(), EventLifecycleType.EVENT_PUBLISHED);

        assertThat(json(capture()).get("payload").get("ticketPrice").decimalValue())
                .isEqualByComparingTo("120.50");
    }

    @Test
    void ticketPriceNullWithoutActiveTiers() throws Exception {
        Event e = event();
        e.setTicketTiers(new ArrayList<>(List.of(tier("10.00", false))));
        writer.record(e, EventLifecycleType.EVENT_PUBLISHED);

        assertThat(json(capture()).get("payload").get("ticketPrice").isNull()).isTrue();
    }

    @Test
    void ticketPriceNullWhenTiersNull() throws Exception {
        Event e = event();
        e.setTicketTiers(null);
        writer.record(e, EventLifecycleType.EVENT_PUBLISHED);

        assertThat(json(capture()).get("payload").get("ticketPrice").isNull()).isTrue();
    }

    @Test
    void convertsLocalTimesFromConfiguredZoneToUtc() throws Exception {
        writer.record(event(), EventLifecycleType.EVENT_PUBLISHED);

        JsonNode payload = json(capture()).get("payload");
        assertThat(payload.get("startDate").asText()).isEqualTo("2026-12-20T16:00:00Z");
        assertThat(payload.get("endDate").asText()).isEqualTo("2026-12-20T19:00:00Z");
    }

    @Test
    void timestampsAreIsoStringsAndSchemaVersionIsOne() throws Exception {
        writer.record(event(), EventLifecycleType.EVENT_PUBLISHED);

        JsonNode root = json(capture());
        assertThat(root.get("occurredAt").isTextual()).isTrue();
        assertThat(root.get("payload").get("startDate").isTextual()).isTrue();
        assertThat(root.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(root.get("eventId").asLong()).isEqualTo(42L);
        assertThat(root.get("eventType").asText()).isEqualTo("EVENT_PUBLISHED");
        assertThat(root.get("eventVersion").asLong()).isEqualTo(3L);
    }

    @Test
    void doesNotLeakPrivateFields() {
        Event e = event();
        e.setDescription("DISTINCT-DESCRIPTION-TEXT");
        e.setShortDescription("DISTINCT-SHORT-TEXT");
        e.setBannerImageUrl("https://cdn.example.com/DISTINCT-BANNER.jpg");
        e.setThumbnailUrl("https://cdn.example.com/DISTINCT-THUMB.jpg");
        Event.EventMetadata metadata = new Event.EventMetadata();
        metadata.setWeatherPolicy("DISTINCT-WEATHER-POLICY");
        e.setMetadata(metadata);
        writer.record(e, EventLifecycleType.EVENT_PUBLISHED);

        String payload = capture().getPayload();
        assertThat(payload)
                .doesNotContain("DISTINCT-DESCRIPTION-TEXT", "DISTINCT-SHORT-TEXT", "DISTINCT-BANNER",
                        "DISTINCT-THUMB", "DISTINCT-WEATHER-POLICY", "98765", "87654", "SecretTierName",
                        "private-contact@example.com", "0820000000")
                .doesNotContain("description", "metadata", "bannerImageUrl", "thumbnailUrl", "user", "Quantity");
    }

    @Test
    void explicitVersionOverloadUsesSuppliedVersion() {
        writer.record(event(), EventLifecycleType.EVENT_CANCELLED, 4L);

        OutboxEvent row = capture();
        assertThat(row.getEventVersion()).isEqualTo(4L);
        assertThat(row.getEventType()).isEqualTo("EVENT_CANCELLED");
    }

    @Test
    void invalidEventThrowsAndSavesNothing() {
        Event e = event();
        e.setTitle(" ");

        assertThatThrownBy(() -> writer.record(e, EventLifecycleType.EVENT_PUBLISHED))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
        verifyNoInteractions(repository);
    }
}
