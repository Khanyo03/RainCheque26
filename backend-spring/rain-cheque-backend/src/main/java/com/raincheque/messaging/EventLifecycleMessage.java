package com.raincheque.messaging;

import java.time.Instant;
import java.util.UUID;

/** Versioned envelope published to raincheque.events.lifecycle.v1. */
public record EventLifecycleMessage(
        UUID messageId,
        Long eventId,
        EventLifecycleType eventType,
        long eventVersion,
        Instant occurredAt,
        int schemaVersion,
        EventLifecyclePayload payload) {

    public static final int SCHEMA_VERSION = 1;
}
