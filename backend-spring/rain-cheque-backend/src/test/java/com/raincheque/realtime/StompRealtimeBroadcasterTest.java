package com.raincheque.realtime;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.raincheque.discovery.DiscoveryEventSummary;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StompRealtimeBroadcasterTest {

    private static final Instant AT = Instant.parse("2026-11-01T09:30:12Z");

    private final SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final RealtimeProperties properties = new RealtimeProperties();
    private StompRealtimeBroadcaster broadcaster;

    private StompRealtimeBroadcaster broadcaster() {
        if (broadcaster == null) {
            broadcaster = new StompRealtimeBroadcaster(template, properties, meters);
        }
        return broadcaster;
    }

    private static DiscoveryEventSummary summary(String title) {
        return new DiscoveryEventSummary(42L, 3, title, "Music", "Arena",
                Instant.parse("2026-12-20T16:00:00Z"), null, -33.9, 18.4, null, new BigDecimal("120.50"),
                "/events/42");
    }

    private double count(String type, String outcome) {
        return meters.get(StompRealtimeBroadcaster.METRIC_NAME)
                .tag("type", type).tag("outcome", outcome).counter().count();
    }

    @Test
    void sendsTheSameUpdateToTheConfiguredTopicAndCountsIt() {
        properties.setTopic("/topic/custom/updates");
        DiscoveryEventUpdate upsert = DiscoveryEventUpdate.upserted(summary("Summer Fest"), AT);
        DiscoveryEventUpdate removed = DiscoveryEventUpdate.removed(7L, 2, AT);

        broadcaster().broadcast(upsert);
        broadcaster().broadcast(removed);

        verify(template).convertAndSend(eq("/topic/custom/updates"), same((Object) upsert));
        verify(template).convertAndSend(eq("/topic/custom/updates"), same((Object) removed));
        assertThat(count("upserted", "sent")).isEqualTo(1);
        assertThat(count("removed", "sent")).isEqualTo(1);
        assertThat(count("upserted", "failed")).isZero();
        assertThat(count("removed", "failed")).isZero();
    }

    @Test
    void sendFailureIsSwallowedAndCounted() {
        doThrow(new MessageDeliveryException("broker down"))
                .when(template).convertAndSend(anyString(), any(Object.class));

        assertThatCode(() -> broadcaster().broadcast(DiscoveryEventUpdate.removed(7L, 2, AT)))
                .doesNotThrowAnyException();
        assertThatCode(() -> broadcaster().broadcast(DiscoveryEventUpdate.upserted(summary("X"), AT)))
                .doesNotThrowAnyException();

        assertThat(count("removed", "failed")).isEqualTo(1);
        assertThat(count("upserted", "failed")).isEqualTo(1);
        assertThat(count("removed", "sent")).isZero();
        assertThat(count("upserted", "sent")).isZero();
    }

    @Test
    void unexpectedRuntimeExceptionIsAlsoSwallowed() {
        doThrow(new IllegalStateException("boom"))
                .when(template).convertAndSend(anyString(), any(Object.class));

        assertThatCode(() -> broadcaster().broadcast(DiscoveryEventUpdate.removed(7L, 2, AT)))
                .doesNotThrowAnyException();
        assertThat(count("removed", "failed")).isEqualTo(1);
    }

    @Test
    void payloadSizeUsesTheTemplateConverter() {
        assertThat(broadcaster().payloadBytes(DiscoveryEventUpdate.removed(7L, 2, AT)))
                .as("no converter, size unknown").isEqualTo(-1);

        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build());
        when(template.getMessageConverter()).thenReturn(converter);

        int normal = broadcaster().payloadBytes(DiscoveryEventUpdate.upserted(summary("Summer Fest"), AT));
        assertThat(normal).isBetween(100, StompRealtimeBroadcaster.PAYLOAD_WARN_BYTES);

        int large = broadcaster().payloadBytes(
                DiscoveryEventUpdate.upserted(summary("x".repeat(5000)), AT));
        assertThat(large).isGreaterThan(StompRealtimeBroadcaster.PAYLOAD_WARN_BYTES);

        // An oversized payload is still sent; the guard only warns.
        broadcaster().broadcast(DiscoveryEventUpdate.upserted(summary("x".repeat(5000)), AT));
        assertThat(count("upserted", "sent")).isEqualTo(1);
    }
}
