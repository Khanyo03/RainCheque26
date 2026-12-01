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
 */
package com.raincheque.location;
