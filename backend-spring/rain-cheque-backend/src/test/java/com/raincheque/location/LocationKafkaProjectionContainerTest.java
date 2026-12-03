package com.raincheque.location;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.messaging.EventLifecycleMessage;
import com.raincheque.messaging.EventLifecyclePayload;
import com.raincheque.messaging.EventLifecycleType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end: lifecycle JSON on Kafka -> EventLifecycleConsumer -> EventLocationProjector -> PostGIS.
 * Starts the full application against PostgreSQL + PostGIS (Flyway V1-V4, Hibernate ddl-auto=validate)
 * and Kafka, with the location module enabled. Also checks the DLT path and that the projector's
 * counters are registered in the application's MeterRegistry.
 *
 * <p>Skipped when Docker is not available. Tests share one context, so each uses its own event IDs.
 */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureMockMvc
@SpringBootTest(classes = RainChequeBackendApplication.class,
        properties = {
                "raincheque.location.enabled=true",
                "raincheque.kafka.enabled=true",
                "raincheque.location.backfill-on-startup=false",
                "spring.flyway.enabled=true",
                "spring.flyway.locations=classpath:db/migration/postgresql",
                "spring.flyway.baseline-on-migrate=false",
                "spring.sql.init.mode=never",
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.jpa.defer-datasource-initialization=false",
                "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
                "spring.kafka.admin.auto-create=true",
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "management.health.mail.enabled=false",
                "spring.data.redis.repositories.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "payment.providers.PAYSTACK.api-key=sk_test_fake_paystack",
                "payment.providers.PAYSTACK.webhook-secret=whsec_test_fake_paystack"
        })
class LocationKafkaProjectionContainerTest {

    private static final String TOPIC = "raincheque.events.lifecycle.v1";
    private static final String DLT_TOPIC = "raincheque.events.lifecycle.v1.DLT";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = LocationTestContainers.postgis();

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = LocationTestContainers.kafka();

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired private MockMvc mockMvc;
    @Autowired private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired private EventLocationRepository repository;
    @Autowired private MeterRegistry meterRegistry;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void publishedMessageIsProjected() throws Exception {
        long id = 9_000_001L;
        send(message(id, 1, EventLifecycleType.EVENT_PUBLISHED, "Jazz on the Square", "PUBLISHED"));

        EventLocation row = awaitRow(id, 1);
        assertThat(row.title()).isEqualTo("Jazz on the Square");
        assertThat(row.status()).isEqualTo("PUBLISHED");
        assertThat(row.category()).isEqualTo("Music");
        assertThat(row.latitude()).isEqualTo(-33.9249);
        assertThat(row.longitude()).isEqualTo(18.4241);
        assertThat(repository.findNearby(new NearbyQuery(-33.9249, 18.4241, 100, null, null, null, 10)))
                .extracting(r -> r.location().eventId()).contains(id);
    }

    @Test
    void olderVersionIsIgnoredAndCancelRemovesFromSearch() throws Exception {
        long id = 9_000_002L;
        double ignoredBefore = counter("ignored").count();

        send(message(id, 5, EventLifecycleType.EVENT_UPDATED, "Version 5", "PUBLISHED"));
        send(message(id, 3, EventLifecycleType.EVENT_UPDATED, "Version 3", "PUBLISHED"));

        awaitRow(id, 5);
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(counter("ignored").count()).isGreaterThan(ignoredBefore));
        assertThat(repository.findById(id).orElseThrow().title()).isEqualTo("Version 5");

        send(message(id, 6, EventLifecycleType.EVENT_CANCELLED, "Version 5", "CANCELLED"));
        EventLocation cancelled = awaitRow(id, 6);
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(repository.findNearby(new NearbyQuery(-33.9249, 18.4241, 100, null, null, null, 200)))
                .extracting(r -> r.location().eventId()).doesNotContain(id);
    }

    @Test
    void invalidMessageGoesToDltAndDoesNotBlockLaterMessages() throws Exception {
        long id = 9_000_003L;
        String key = String.valueOf(id);
        String invalid = "{not valid json " + UUID.randomUUID();

        // Same key, so both records land on the same partition and the valid one is behind the invalid one.
        kafkaTemplate.send(TOPIC, key, invalid).get(10, TimeUnit.SECONDS);
        send(message(id, 1, EventLifecycleType.EVENT_PUBLISHED, "After the poison pill", "PUBLISHED"));

        assertThat(awaitRow(id, 1).title()).isEqualTo("After the poison pill");

        try (KafkaConsumer<String, String> dlt = dltConsumer()) {
            dlt.subscribe(List.of(DLT_TOPIC));
            List<String> seen = new ArrayList<>();
            await().atMost(TIMEOUT).untilAsserted(() -> {
                for (ConsumerRecord<String, String> r : dlt.poll(Duration.ofMillis(500))) {
                    seen.add(r.value());
                }
                assertThat(seen).contains(invalid);
            });
        }
    }

    @Test
    void projectorCountersAreRegisteredInApplicationMeterRegistry() throws Exception {
        // If the ObjectProvider<MeterRegistry> wiring fell back to a private SimpleMeterRegistry, these
        // meters would not exist in the context registry.
        assertThat(meterRegistry.find(EventLocationProjector.METRIC_NAME).tag("outcome", "applied").counter())
                .isNotNull();
        assertThat(meterRegistry.find(EventLocationProjector.METRIC_NAME).tag("outcome", "ignored").counter())
                .isNotNull();

        double appliedBefore = counter("applied").count();
        long id = 9_000_004L;
        send(message(id, 1, EventLifecycleType.EVENT_PUBLISHED, "Counted", "PUBLISHED"));
        awaitRow(id, 1);

        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(counter("applied").count()).isGreaterThan(appliedBefore));
    }

    @Test
    void projectedEventIsServedByDiscoveryEndpointsAndCancelledEventDisappears() throws Exception {
        long id = 9_000_005L;
        send(message(id, 1, EventLifecycleType.EVENT_PUBLISHED, "Discoverable", "PUBLISHED"));
        awaitRow(id, 1);

        // The event is not in the JPA tables, so there is no ticket tier and minPrice is null.
        mockMvc.perform(get("/api/v1/discovery/events/nearby")
                        .param("latitude", "-33.9249").param("longitude", "18.4241").param("radiusMeters", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == " + id + ")].title").value("Discoverable"))
                .andExpect(jsonPath("$.items[?(@.id == " + id + ")].minPrice").value(
                        org.hamcrest.Matchers.contains((Object) null)));
        mockMvc.perform(get("/api/v1/discovery/events")
                        .param("north", "-33.0").param("south", "-34.0").param("east", "19.0").param("west", "18.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == " + id + ")].detailsPath").value("/events/" + id));
        mockMvc.perform(get("/api/v1/discovery/events/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("Discoverable"))
                .andExpect(jsonPath("$.minPrice").value(org.hamcrest.Matchers.nullValue()));

        send(message(id, 2, EventLifecycleType.EVENT_CANCELLED, "Discoverable", "CANCELLED"));
        awaitRow(id, 2);

        mockMvc.perform(get("/api/v1/discovery/events/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/discovery/events/nearby")
                        .param("latitude", "-33.9249").param("longitude", "18.4241").param("radiusMeters", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == " + id + ")]").isEmpty());
        mockMvc.perform(get("/api/v1/discovery/events")
                        .param("north", "-33.0").param("south", "-34.0").param("east", "19.0").param("west", "18.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == " + id + ")]").isEmpty());
    }

    // ---------------------------------------------------------------- helpers

    private Counter counter(String outcome) {
        return meterRegistry.get(EventLocationProjector.METRIC_NAME).tag("outcome", outcome).counter();
    }

    private EventLifecycleMessage message(long id, long version, EventLifecycleType type, String title,
                                          String status) {
        EventLifecyclePayload payload = new EventLifecyclePayload(id, title, "Music", "City Hall",
                "Darling Street, Cape Town", -33.9249, 18.4241,
                Instant.parse("2030-05-01T18:00:00Z"), Instant.parse("2030-05-01T21:00:00Z"),
                new BigDecimal("150.00"), status);
        return new EventLifecycleMessage(UUID.randomUUID(), id, type, version, Instant.now(),
                EventLifecycleMessage.SCHEMA_VERSION, payload);
    }

    private void send(EventLifecycleMessage message) throws Exception {
        String json = objectMapper.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .writeValueAsString(message);
        kafkaTemplate.send(TOPIC, String.valueOf(message.eventId()), json).get(10, TimeUnit.SECONDS);
    }

    private EventLocation awaitRow(long id, long version) {
        return await().atMost(TIMEOUT).until(() -> repository.findById(id)
                        .filter(r -> r.eventVersion() == version),
                Optional::isPresent).orElseThrow();
    }

    private KafkaConsumer<String, String> dltConsumer() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(props);
    }
}
