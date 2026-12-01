package com.raincheque.location;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.raincheque.messaging.EventLifecycleMessage;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class LocationKafkaConfigTest {

    // removeClassification mutates the handler, so each test builds its own.
    // It returns the previous entry: FALSE = not retryable, TRUE/null = retryable (default).
    private static DefaultErrorHandler newHandler() {
        return LocationKafkaConfig.build(mock(DeadLetterPublishingRecoverer.class), 1L);
    }

    @Test
    void validationAndParseFailuresAreNotRetried() {
        DefaultErrorHandler handler = newHandler();
        assertThat(handler.removeClassification(InvalidLifecycleMessageException.class)).isFalse();
        assertThat(handler.removeClassification(IllegalArgumentException.class)).isFalse();
    }

    @Test
    void transientFailuresAreRetried() {
        DefaultErrorHandler handler = newHandler();
        assertThat(handler.removeClassification(IllegalStateException.class)).isNotEqualTo(Boolean.FALSE);
    }

    @Test
    void consumerParsesProducerJsonAndRejectsGarbage() {
        EventLifecycleConsumer consumer = new EventLifecycleConsumer(null,
                new ObjectMapper().registerModule(new JavaTimeModule()));
        String json = """
                {"messageId":"0b6f0d1e-6d5a-4c53-9a8e-7f3f8f2f9c11","eventId":42,"eventType":"EVENT_PUBLISHED",
                 "eventVersion":1,"occurredAt":"2026-11-01T09:30:12.345678Z","schemaVersion":1,
                 "payload":{"id":42,"title":"Summer Fest","latitude":-33.9,"longitude":18.4,
                 "startDate":"2026-12-20T16:00:00Z","status":"PUBLISHED"}}""";
        EventLifecycleMessage m = consumer.parse(json);
        assertThat(m.eventId()).isEqualTo(42L);
        assertThat(m.payload().startDate().toString()).isEqualTo("2026-12-20T16:00:00Z");
        assertThatThrownBy(() -> consumer.parse("not json")).isInstanceOf(InvalidLifecycleMessageException.class);
        assertThatThrownBy(() -> consumer.parse(null)).isInstanceOf(InvalidLifecycleMessageException.class);
    }
}
