package com.raincheque.messaging;

import org.springframework.stereotype.Component;

@Component
public class EventLifecycleMessageValidator {

    public void validate(EventLifecycleMessage message) {
        if (message == null) {
            throw new IllegalArgumentException("Lifecycle message must not be null");
        }
        if (message.messageId() == null) {
            throw new IllegalArgumentException("Lifecycle message messageId must not be null");
        }
        if (message.eventId() == null) {
            throw new IllegalArgumentException("Lifecycle message eventId must not be null");
        }
        if (message.eventType() == null) {
            throw new IllegalArgumentException("Lifecycle message eventType must not be null");
        }
        if (message.occurredAt() == null) {
            throw new IllegalArgumentException("Lifecycle message occurredAt must not be null");
        }
        if (message.payload() == null) {
            throw new IllegalArgumentException("Lifecycle message payload must not be null");
        }
        if (message.schemaVersion() != EventLifecycleMessage.SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported lifecycle schemaVersion: " + message.schemaVersion());
        }
        if (message.eventVersion() < 0) {
            throw new IllegalArgumentException("Lifecycle message eventVersion must not be negative");
        }
        EventLifecyclePayload payload = message.payload();
        if (payload.id() == null) {
            throw new IllegalArgumentException("Lifecycle payload id must not be null");
        }
        if (!payload.id().equals(message.eventId())) {
            throw new IllegalArgumentException("Lifecycle payload id must equal eventId");
        }
        if (payload.title() == null || payload.title().isBlank()) {
            throw new IllegalArgumentException("Lifecycle payload title must not be blank");
        }
        if (payload.status() == null || payload.status().isBlank()) {
            throw new IllegalArgumentException("Lifecycle payload status must not be blank");
        }
    }
}
