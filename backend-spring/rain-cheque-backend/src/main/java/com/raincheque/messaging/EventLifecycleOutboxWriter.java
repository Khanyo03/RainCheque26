package com.raincheque.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.raincheque.entity.Event;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.Venue;
import com.raincheque.observability.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Writes lifecycle messages to the outbox inside the caller's transaction. */
@Component
public class EventLifecycleOutboxWriter {

    private final OutboxEventRepository outboxRepository;
    private final EventLifecycleMessageValidator validator;
    private final ObjectMapper objectMapper;
    private final ZoneId zone;

    public EventLifecycleOutboxWriter(OutboxEventRepository outboxRepository,
                                      EventLifecycleMessageValidator validator,
                                      ObjectMapper objectMapper,
                                      @Value("${raincheque.events.time-zone:Africa/Johannesburg}") String timeZone) {
        this.outboxRepository = outboxRepository;
        this.validator = validator;
        // Private copy: ISO-8601 timestamps for Kafka without touching the shared REST mapper.
        this.objectMapper = objectMapper.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.zone = ZoneId.of(timeZone);
    }

    /** Records a message using the event's current (post-flush) version. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Event event, EventLifecycleType type) {
        record(event, type, event.getVersion());
    }

    /**
     * Records a message with an explicit version. Deletes pass {@code event.getVersion() + 1}
     * because the row is removed and no flush will bump the version.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Event event, EventLifecycleType type, long eventVersion) {
        EventLifecycleMessage message = new EventLifecycleMessage(
                UUID.randomUUID(),
                event.getId(),
                type,
                eventVersion,
                Instant.now(),
                EventLifecycleMessage.SCHEMA_VERSION,
                toPayload(event));
        validator.validate(message);

        OutboxEvent row = new OutboxEvent();
        row.setMessageId(message.messageId());
        row.setAggregateId(message.eventId());
        row.setEventType(type.name());
        row.setEventVersion(eventVersion);
        row.setOccurredAt(message.occurredAt());
        row.setCorrelationId(CorrelationIdFilter.sanitize(MDC.get(CorrelationIdFilter.MDC_KEY)));
        try {
            row.setPayload(objectMapper.writeValueAsString(message));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialise lifecycle message for event " + event.getId(), e);
        }
        outboxRepository.save(row);
    }

    private EventLifecyclePayload toPayload(Event event) {
        Venue venue = event.getVenue();
        BigDecimal minPrice = event.getTicketTiers() == null ? null
                : event.getTicketTiers().stream()
                        .filter(t -> Boolean.TRUE.equals(t.getIsActive()))
                        .map(TicketTier::getPrice)
                        .filter(Objects::nonNull)
                        .min(Comparator.naturalOrder())
                        .orElse(null);
        return new EventLifecyclePayload(
                event.getId(),
                event.getTitle(),
                event.getCategory(),
                venue == null ? null : venue.getName(),
                venue == null ? null : joinAddress(venue),
                venue == null ? null : venue.getLatitude(),
                venue == null ? null : venue.getLongitude(),
                toInstant(event.getStartTime()),
                toInstant(event.getEndTime()),
                minPrice,
                event.getStatus() == null ? null : event.getStatus().name());
    }

    private static String joinAddress(Venue venue) {
        String joined = Stream.of(venue.getAddress(), venue.getCity(), venue.getCountry())
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(", "));
        return joined.isEmpty() ? null : joined;
    }

    private Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.atZone(zone).toInstant();
    }
}
