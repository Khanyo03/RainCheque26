package com.raincheque.location;

import com.raincheque.messaging.EventLifecycleMessage;
import com.raincheque.messaging.EventLifecycleMessageValidator;
import com.raincheque.messaging.EventLifecyclePayload;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Applies lifecycle messages to the {@code event_location} projection.
 * Cancellations are stored as status CANCELLED (not deleted) so stale messages stay rejected.
 */
@Service
@ConditionalOnProperty(prefix = "raincheque.location", name = "enabled", havingValue = "true")
@Slf4j
public class EventLocationProjector {

    static final String METRIC_NAME = "raincheque.location.projection";

    private final EventLocationRepository repository;
    private final EventLifecycleMessageValidator validator;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;
    private final Counter appliedCounter;
    private final Counter ignoredCounter;

    @org.springframework.beans.factory.annotation.Autowired
    public EventLocationProjector(EventLocationRepository repository, EventLifecycleMessageValidator validator,
                                  ObjectProvider<MeterRegistry> meterRegistry,
                                  ApplicationEventPublisher eventPublisher) {
        this(repository, validator, Clock.systemUTC(), meterRegistry.getIfAvailable(SimpleMeterRegistry::new),
                eventPublisher);
    }

    EventLocationProjector(EventLocationRepository repository, EventLifecycleMessageValidator validator,
                           Clock clock, MeterRegistry meterRegistry) {
        this(repository, validator, clock, meterRegistry, event -> { });
    }

    EventLocationProjector(EventLocationRepository repository, EventLifecycleMessageValidator validator,
                           Clock clock, MeterRegistry meterRegistry, ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
        this.repository = repository;
        this.validator = validator;
        this.clock = clock;
        this.appliedCounter = Counter.builder(METRIC_NAME).tag("outcome", "applied")
                .description("Lifecycle messages applied to the location projection").register(meterRegistry);
        this.ignoredCounter = Counter.builder(METRIC_NAME).tag("outcome", "ignored")
                .description("Lifecycle messages ignored as duplicate or stale").register(meterRegistry);
    }

    /**
     * Validates and applies a message. Invalid messages throw {@link IllegalArgumentException}.
     * Duplicate (equal version) and stale (lower version) messages do not throw: they return
     * {@link ProjectionOutcome#IGNORED_STALE_OR_DUPLICATE} so the consumer acknowledges and skips them
     * without retry or DLT. See {@link ProjectionOutcome} for the full version rules.
     *
     * <p>Runs in one transaction so the upsert commits when this method returns. When a message is
     * applied, an {@link EventLocationChanged} event is published inside that transaction; transactional
     * listeners run only after commit (and not on rollback). Publishing is best-effort: a failure is
     * logged and never changes the outcome.
     */
    @Transactional
    public ProjectionOutcome apply(EventLifecycleMessage message) {
        validator.validate(message);
        EventLocation loc = toLocation(message);
        if (repository.upsert(loc) > 0) {
            appliedCounter.increment();
            log.info("Projected event {} version {} type {} status {}",
                    loc.eventId(), loc.eventVersion(), message.eventType(), loc.status());
            publishChange(message, loc);
            return ProjectionOutcome.APPLIED;
        }
        ignoredCounter.increment();
        log.debug("Ignored duplicate/stale event {} version {} type {} (stored version is equal or higher)",
                loc.eventId(), loc.eventVersion(), message.eventType());
        return ProjectionOutcome.IGNORED_STALE_OR_DUPLICATE;
    }

    private void publishChange(EventLifecycleMessage message, EventLocation loc) {
        try {
            eventPublisher.publishEvent(new EventLocationChanged(loc.eventId(), loc.eventVersion(),
                    message.eventType(), loc.status(), message.occurredAt()));
        } catch (RuntimeException e) {
            log.warn("Could not publish change event for event {} version {}: {}",
                    loc.eventId(), loc.eventVersion(), e.toString());
        }
    }

    EventLocation toLocation(EventLifecycleMessage message) {
        EventLifecyclePayload p = message.payload();
        if (p.startDate() == null) {
            throw new IllegalArgumentException("Lifecycle payload startDate must not be null");
        }
        Double lat = p.latitude();
        Double lng = p.longitude();
        if (!validCoordinates(lat, lng)) {
            if (lat != null || lng != null) {
                log.warn("Event {} has unusable coordinates; storing without location", message.eventId());
            }
            lat = null;
            lng = null;
        }
        // The payload status is authoritative; a cancel message always stores CANCELLED.
        String status = message.eventType() == com.raincheque.messaging.EventLifecycleType.EVENT_CANCELLED
                ? "CANCELLED" : p.status();
        return new EventLocation(
                message.eventId(),
                message.eventVersion(),
                p.title(),
                p.category(),
                status,
                p.startDate(),
                p.endDate(),
                p.venueName(),
                lat,
                lng,
                Instant.now(clock));
    }

    private static boolean validCoordinates(Double lat, Double lng) {
        return lat != null && lng != null
                && !lat.isNaN() && !lng.isNaN()
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }
}
