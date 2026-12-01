package com.raincheque.messaging;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventLifecycleMessageValidatorTest {

    private final EventLifecycleMessageValidator validator = new EventLifecycleMessageValidator();

    private static EventLifecyclePayload payload(Long id, String title, String status) {
        return new EventLifecyclePayload(id, title, "Music", "Venue", "1 Main St, Cape Town, South Africa",
                -33.9, 18.4, Instant.parse("2026-12-20T16:00:00Z"), Instant.parse("2026-12-20T19:00:00Z"),
                new BigDecimal("100.00"), status);
    }

    private static EventLifecycleMessage message(UUID messageId, Long eventId, EventLifecycleType type,
                                                 long version, Instant occurredAt, int schemaVersion,
                                                 EventLifecyclePayload payload) {
        return new EventLifecycleMessage(messageId, eventId, type, version, occurredAt, schemaVersion, payload);
    }

    private static EventLifecycleMessage valid() {
        return message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, "Title", "PUBLISHED"));
    }

    @Test
    @DisplayName("a valid message passes")
    void validMessagePasses() {
        assertThatCode(() -> validator.validate(valid())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("version zero is accepted")
    void versionZeroAccepted() {
        EventLifecycleMessage m = message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 0,
                Instant.now(), 1, payload(1L, "Title", "PUBLISHED"));
        assertThatCode(() -> validator.validate(m)).doesNotThrowAnyException();
    }

    private void assertRejected(EventLifecycleMessage m) {
        assertThatThrownBy(() -> validator.validate(m)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullMessage() {
        assertRejected(null);
    }

    @Test
    void rejectsNullMessageId() {
        assertRejected(message(null, 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsNullEventId() {
        assertRejected(message(UUID.randomUUID(), null, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsNullEventType() {
        assertRejected(message(UUID.randomUUID(), 1L, null, 1, Instant.now(), 1, payload(1L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsNullOccurredAt() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, null, 1,
                payload(1L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsNullPayload() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1, null));
    }

    @Test
    void rejectsUnsupportedSchemaVersion() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 2,
                payload(1L, "T", "PUBLISHED")));
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 0,
                payload(1L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsNegativeEventVersion() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, -1, Instant.now(), 1,
                payload(1L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsNullPayloadId() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(null, "T", "PUBLISHED")));
    }

    @Test
    void rejectsPayloadIdDifferentFromEventId() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(2L, "T", "PUBLISHED")));
    }

    @Test
    void rejectsBlankTitle() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, "  ", "PUBLISHED")));
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, null, "PUBLISHED")));
    }

    @Test
    void rejectsBlankStatus() {
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, "T", " ")));
        assertRejected(message(UUID.randomUUID(), 1L, EventLifecycleType.EVENT_PUBLISHED, 1, Instant.now(), 1,
                payload(1L, "T", null)));
    }
}
