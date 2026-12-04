package com.raincheque.realtime;

import com.raincheque.discovery.DiscoveryEventSummary;

import java.time.Instant;

/**
 * Message broadcast on the discovery topic.
 *
 * <p>Null fields are serialised as {@code null} (Boot's default, same as the REST API), so the
 * key set is always exactly: type, eventId, version, occurredAt, summary.
 *
 * @param type       upsert or remove
 * @param eventId    event id
 * @param version    event version; clients apply only if higher than the version they know
 * @param occurredAt when the change was made (UTC, ISO-8601 string on the wire)
 * @param summary    public summary for EVENT_UPSERTED; always null for EVENT_REMOVED
 */
public record DiscoveryEventUpdate(
        DiscoveryUpdateType type,
        Long eventId,
        long version,
        Instant occurredAt,
        DiscoveryEventSummary summary) {

    public static DiscoveryEventUpdate upserted(DiscoveryEventSummary summary, Instant occurredAt) {
        return new DiscoveryEventUpdate(
                DiscoveryUpdateType.EVENT_UPSERTED, summary.id(), summary.version(), occurredAt, summary);
    }

    public static DiscoveryEventUpdate removed(Long eventId, long version, Instant occurredAt) {
        return new DiscoveryEventUpdate(DiscoveryUpdateType.EVENT_REMOVED, eventId, version, occurredAt, null);
    }
}
