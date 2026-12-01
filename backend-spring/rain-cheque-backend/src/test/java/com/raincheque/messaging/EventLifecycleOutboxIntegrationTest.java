package com.raincheque.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.dto.EventRequest;
import com.raincheque.dto.StatusRequest;
import com.raincheque.entity.Event;
import com.raincheque.entity.Venue;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.VenueRepository;
import com.raincheque.service.EventService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end check that lifecycle changes write outbox rows atomically with the event change. */
@SpringBootTest(classes = RainChequeBackendApplication.class,
        properties = {
                "management.health.mail.enabled=false",
                "spring.datasource.url=jdbc:h2:mem:outboxtest;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.sql.init.mode=never",
                "spring.data.redis.repositories.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "raincheque.kafka.enabled=false",
                "payment.default-provider=STRIPE",
                "payment.providers.STRIPE.enabled=false",
                "payment.providers.STRIPE.api-key=sk_test_fake",
                "payment.providers.STRIPE.webhook-secret=whsec_test_fake",
                "payment.providers.PAYSTACK.api-key=sk_test_fake_paystack",
                "payment.providers.PAYSTACK.webhook-secret=whsec_test_fake_paystack"
        })
@ActiveProfiles("dev")
class EventLifecycleOutboxIntegrationTest {

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired private ApplicationContext context;
    @Autowired private EventService eventService;
    @Autowired private EventRepository eventRepository;
    @Autowired private VenueRepository venueRepository;
    @Autowired private OutboxEventRepository outboxRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ObjectMapper objectMapper;

    private Long venueId;

    @BeforeEach
    void setUp() {
        cleanUp();
        Venue venue = new Venue();
        venue.setName("Test Venue");
        venue.setAddress("1 Main Road");
        venue.setCity("Cape Town");
        venue.setCountry("South Africa");
        venue.setCapacity(1000);
        venue.setLatitude(-33.92);
        venue.setLongitude(18.42);
        venueId = venueRepository.save(venue).getId();
    }

    @AfterEach
    void cleanUp() {
        outboxRepository.deleteAll();
        eventRepository.deleteAll();
        venueRepository.deleteAll();
    }

    private EventRequest request(String title) {
        return new EventRequest(title, "desc", "short", venueId,
                LocalDateTime.of(2030, 5, 1, 18, 0), LocalDateTime.of(2030, 5, 1, 21, 0),
                "Music", false, null);
    }

    private List<OutboxEvent> rows() {
        return outboxRepository.findAll().stream().sorted((a, b) -> a.getId().compareTo(b.getId())).toList();
    }

    private long persistedVersion(Long eventId) {
        return eventRepository.findById(eventId).orElseThrow().getVersion();
    }

    @Test
    void relayBeanIsAbsentWhenKafkaDisabled() {
        assertThat(context.getBeansOfType(OutboxRelay.class)).isEmpty();
    }

    @Test
    void draftLifecycleWritesNoRows() {
        Long id = eventService.createEvent(request("Draft event")).getId();
        eventService.updateEvent(id, request("Edited draft"));
        eventService.deleteEvent(id);

        assertThat(rows()).isEmpty();
    }

    @Test
    void publishEditCancelWriteOrderedRows() throws Exception {
        Long id = eventService.createEvent(request("Lifecycle event")).getId();
        assertThat(rows()).isEmpty();

        eventService.updateStatus(id, new StatusRequest(Event.EventStatus.PUBLISHED));
        List<OutboxEvent> afterPublish = rows();
        assertThat(afterPublish).hasSize(1);
        OutboxEvent published = afterPublish.get(0);
        assertThat(published.getEventType()).isEqualTo("EVENT_PUBLISHED");
        assertThat(published.getAggregateId()).isEqualTo(id);
        assertThat(published.getEventVersion()).isEqualTo(persistedVersion(id));
        assertThat(published.getPublishedAt()).isNull();
        JsonNode json = objectMapper.readTree(published.getPayload());
        assertThat(json.get("eventId").asLong()).isEqualTo(id);
        assertThat(json.get("payload").get("id").asLong()).isEqualTo(id);
        assertThat(json.get("payload").get("title").asText()).isEqualTo("Lifecycle event");
        assertThat(json.get("payload").get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(json.get("schemaVersion").asInt()).isEqualTo(1);

        eventService.updateEvent(id, request("Lifecycle event v2"));
        List<OutboxEvent> afterEdit = rows();
        assertThat(afterEdit).hasSize(2);
        OutboxEvent updated = afterEdit.get(1);
        assertThat(updated.getEventType()).isEqualTo("EVENT_UPDATED");
        assertThat(updated.getEventVersion()).isGreaterThan(published.getEventVersion());
        assertThat(updated.getEventVersion()).isEqualTo(persistedVersion(id));

        eventService.updateStatus(id, new StatusRequest(Event.EventStatus.CANCELLED));
        List<OutboxEvent> afterCancel = rows();
        assertThat(afterCancel).hasSize(3);
        OutboxEvent cancelled = afterCancel.get(2);
        assertThat(cancelled.getEventType()).isEqualTo("EVENT_CANCELLED");
        assertThat(cancelled.getEventVersion()).isGreaterThan(updated.getEventVersion());
        assertThat(cancelled.getEventVersion()).isEqualTo(persistedVersion(id));
    }

    @Test
    void deletingPublishedEventWritesCancelledWithNextVersion() {
        Long id = eventService.createEvent(request("To delete")).getId();
        eventService.updateStatus(id, new StatusRequest(Event.EventStatus.PUBLISHED));
        long versionBeforeDelete = persistedVersion(id);

        eventService.deleteEvent(id);

        List<OutboxEvent> rows = rows();
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).getEventType()).isEqualTo("EVENT_CANCELLED");
        assertThat(rows.get(1).getEventVersion()).isEqualTo(versionBeforeDelete + 1);
        assertThat(eventRepository.findById(id)).isEmpty();
    }

    @Test
    void rolledBackEventChangeLeavesNoOutboxRow() {
        Long id = eventService.createEvent(request("Rollback event")).getId();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            eventService.updateStatus(id, new StatusRequest(Event.EventStatus.PUBLISHED));
            status.setRollbackOnly();
        });

        assertThat(rows()).isEmpty();
        assertThat(eventRepository.findById(id).orElseThrow().getStatus()).isEqualTo(Event.EventStatus.DRAFT);
    }
}
