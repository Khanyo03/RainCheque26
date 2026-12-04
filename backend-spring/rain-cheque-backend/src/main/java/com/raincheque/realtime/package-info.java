/**
 * Real-time discovery updates (Phase 5): pushes public map changes to browsers over WebSocket.
 *
 * <h2>Transport</h2>
 * Public, read-only STOMP over WebSocket with SockJS fallback. Endpoint {@code /ws}, topic
 * {@code /topic/discovery/events}, in-memory simple broker (single instance for the MVP). Clients
 * cannot send application messages.
 *
 * <h2>Gating</h2>
 * {@code raincheque.realtime.enabled} (env {@code RAINCHEQUE_REALTIME_ENABLED}, default false;
 * true in the {@code local} profile). Default, dev and test contexts load only
 * {@link com.raincheque.realtime.RealtimeProperties}. The feature needs the location module and
 * Kafka, since updates come from the projection.
 *
 * <h2>Contract</h2>
 * Every message is a {@link com.raincheque.realtime.DiscoveryEventUpdate}: EVENT_UPSERTED carries a
 * {@link com.raincheque.discovery.DiscoveryEventSummary} (public fields only); EVENT_REMOVED carries
 * only id and version. See docs/discovery/realtime-contract.md.
 *
 * <h2>Serialisation</h2>
 * Spring Boot 3.5 registers a {@code MappingJackson2MessageConverter} backed by Boot's own
 * {@code ObjectMapper} for STOMP (WebSocketMessagingAutoConfiguration), so Instants are ISO-8601
 * strings. Do not create another ObjectMapper or override {@code configureMessageConverters}.
 * Test mappers must disable {@code WRITE_DATES_AS_TIMESTAMPS} (or use Boot's auto-configured
 * ObjectMapper); {@code Jackson2ObjectMapperBuilder} alone writes Instants as numbers.
 *
 * <h2>Ordering (design decision)</h2>
 * Broadcasts are triggered by the location projector after a successful, applied upsert (a Spring
 * application event, delivered after commit), not by a second Kafka consumer. This guarantees a
 * client that refetches on receipt sees the change, and duplicate or stale Kafka messages (which the
 * projector ignores) are never broadcast. A separate consumer group would race the projector.
 */
package com.raincheque.realtime;
