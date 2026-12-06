package com.raincheque.realtime;

import com.raincheque.discovery.DiscoveryEventSummary;
import com.raincheque.discovery.DiscoveryService;
import com.raincheque.location.EventLocationChanged;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Optional;

/**
 * Turns committed projection changes into {@link DiscoveryEventUpdate} messages. Runs after the
 * projector's transaction commits, so the summary lookup sees the new row. Never throws: broadcasting
 * is best-effort and must not make the Kafka consumer retry or dead-letter a message.
 */
@Component
@ConditionalOnExpression("'${raincheque.realtime.enabled:false}' == 'true' and '${raincheque.location.enabled:false}' == 'true'")
@Slf4j
public class RealtimeUpdateListener {

    private final DiscoveryService discoveryService;
    private final RealtimeBroadcaster broadcaster;

    public RealtimeUpdateListener(DiscoveryService discoveryService, RealtimeBroadcaster broadcaster) {
        this.discoveryService = discoveryService;
        this.broadcaster = broadcaster;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLocationChanged(EventLocationChanged change) {
        try {
            broadcaster.broadcast(toUpdate(change));
        } catch (RuntimeException e) {
            log.warn("Realtime update for event {} version {} failed: {}",
                    change.eventId(), change.version(), e.toString());
        }
    }

    DiscoveryEventUpdate toUpdate(EventLocationChanged change) {
        DiscoveryUpdateType type = DiscoveryUpdateType.from(change.lifecycleType(), change.status());
        if (type == DiscoveryUpdateType.EVENT_UPSERTED) {
            Optional<DiscoveryEventSummary> summary = discoveryService.findPublishedEvent(change.eventId());
            if (summary.isPresent()) {
                // The summary carries the stored version (may be newer than this change); time is from the message.
                return new DiscoveryEventUpdate(DiscoveryUpdateType.EVENT_UPSERTED, change.eventId(),
                        summary.get().version(), change.occurredAt(), summary.get());
            }
        }
        return DiscoveryEventUpdate.removed(change.eventId(), change.version(), change.occurredAt());
    }
}
