/**
 * Location module: owns the {@code event_location} PostGIS projection used for
 * map discovery (nearby and bounds queries).
 *
 * <p>The projection is fed by Kafka topic {@code raincheque.events.lifecycle.v1}
 * (see {@code com.raincheque.messaging}: EventLifecycleMessage,
 * EventLifecyclePayload, EventLifecycleType). Components that need PostGIS or
 * Kafka must be gated with
 * {@code @ConditionalOnProperty(prefix = "raincheque.location", name = "enabled", havingValue = "true")}
 * so default, dev and test profiles (H2) are unaffected.
 *
 * <p>When {@link com.raincheque.location.EventLocationProjector} applies a message (not for stale or
 * duplicate ones) it publishes {@link com.raincheque.location.EventLocationChanged} inside its
 * transaction. Listeners, such as the realtime module, should use
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)}. This module must not depend on
 * {@code com.raincheque.realtime}.
 */
package com.raincheque.location;
