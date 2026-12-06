package com.raincheque.location;

import com.raincheque.messaging.EventLifecycleType;

import java.time.Instant;

/**
 * Spring application event published by {@link EventLocationProjector} when a lifecycle message was
 * applied to the projection (never for stale or duplicate messages). Listeners should use
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)} so they see the committed row.
 *
 * @param eventId       event id
 * @param version       event version that was applied
 * @param lifecycleType lifecycle message type
 * @param status        status stored in the projection (CANCELLED for cancel messages)
 * @param occurredAt    when the change was made, taken from the lifecycle message
 */
public record EventLocationChanged(
        long eventId,
        long version,
        EventLifecycleType lifecycleType,
        String status,
        Instant occurredAt) {
}
