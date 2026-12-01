package com.raincheque.location;

import com.raincheque.entity.Event;
import com.raincheque.messaging.EventLifecycleOutboxWriter;
import com.raincheque.messaging.EventLifecycleType;
import com.raincheque.repository.EventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * If the projection is empty, enqueues EVENT_PUBLISHED for every published event so they flow through
 * the normal outbox/Kafka path. Safe to repeat: the versioned upsert ignores duplicates.
 */
@Component
@ConditionalOnExpression("'${raincheque.location.enabled:false}' == 'true' and '${raincheque.kafka.enabled:false}' == 'true'")
@Slf4j
public class LocationBackfillRunner {

    private static final int PAGE_SIZE = 100;

    private final LocationProperties properties;
    private final EventLocationRepository locationRepository;
    private final EventRepository eventRepository;
    private final EventLifecycleOutboxWriter outboxWriter;
    private final TransactionTemplate tx;

    public LocationBackfillRunner(LocationProperties properties,
                                  EventLocationRepository locationRepository,
                                  EventRepository eventRepository,
                                  EventLifecycleOutboxWriter outboxWriter,
                                  TransactionTemplate tx) {
        this.properties = properties;
        this.locationRepository = locationRepository;
        this.eventRepository = eventRepository;
        this.outboxWriter = outboxWriter;
        this.tx = tx;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!properties.isBackfillOnStartup()) {
            return;
        }
        try {
            run();
        } catch (RuntimeException e) {
            // A failed backfill must not stop the application from starting.
            log.error("Location backfill failed: {}", e.toString());
        }
    }

    int run() {
        if (locationRepository.count() > 0) {
            log.info("Location projection not empty; skipping backfill");
            return 0;
        }
        int total = 0;
        int page = 0;
        int count;
        do {
            final int current = page++;
            Integer n = tx.execute(status -> {
                Page<Event> p = eventRepository.findByStatus(Event.EventStatus.PUBLISHED,
                        PageRequest.of(current, PAGE_SIZE, Sort.by("id").ascending()));
                p.forEach(e -> outboxWriter.record(e, EventLifecycleType.EVENT_PUBLISHED));
                return p.getNumberOfElements();
            });
            count = n == null ? 0 : n;
            total += count;
        } while (count == PAGE_SIZE);
        log.info("Location backfill enqueued {} published events", total);
        return total;
    }
}
