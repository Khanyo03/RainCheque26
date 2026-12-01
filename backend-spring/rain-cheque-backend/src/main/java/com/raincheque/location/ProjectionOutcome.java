package com.raincheque.location;

/**
 * Result of applying one lifecycle message to the {@code event_location} projection.
 *
 * <p>Version rules (enforced by the upsert's {@code WHERE event_location.event_version < EXCLUDED.event_version}):
 * <ul>
 *   <li>No row for the event yet: the message is inserted whatever its version ({@link #APPLIED}).</li>
 *   <li>Message version higher than the stored version: the row is replaced ({@link #APPLIED}).</li>
 *   <li>Equal version: a duplicate redelivery ({@link #IGNORED_STALE_OR_DUPLICATE}).</li>
 *   <li>Lower version: an out-of-order, stale message ({@link #IGNORED_STALE_OR_DUPLICATE}).</li>
 * </ul>
 * An ignored message is a normal outcome. It never throws, is not retried and never goes to the DLT;
 * the consumer acknowledges it and moves on.
 */
public enum ProjectionOutcome {
    APPLIED,
    IGNORED_STALE_OR_DUPLICATE
}
