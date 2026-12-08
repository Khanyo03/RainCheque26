# Map-based event discovery

Public map of published events (Google Maps on the frontend, PostGIS on the backend), kept up to date through Kafka and pushed to browsers over STOMP. It runs inside the existing Spring Boot backend (modular monolith, no API Gateway).

## Documents

| Document | Purpose |
|---|---|
| [discovery-api.md](discovery-api.md) | REST endpoints, parameters, limits, errors, rate limits, correlation ID, OpenAPI, routing and CORS |
| [realtime-contract.md](realtime-contract.md) | STOMP endpoint, topic, message format, ordering, read-only rules, limits, reconnect |
| [kafka-contract.md](kafka-contract.md) | Lifecycle topic, message envelope, outbox and relay, consumer retries and DLT, versioning, compatibility policy |
| [privacy-review.md](privacy-review.md) | Which fields public outputs may carry, and why |
| [frontend.md](frontend.md) | Discovery page: Places search box and live updates in the React app |
| [frontend-tests.md](frontend-tests.md) | Frontend test coverage for the discovery page |
| [realtime-tests.md](realtime-tests.md) | Backend and frontend test coverage for live updates |
| [google-maps-key.md](google-maps-key.md) | Creating and restricting the Google Maps browser key |
| [environment-variables.md](environment-variables.md) | Every backend and frontend variable, defaults and secrets policy |
| [local-setup.md](local-setup.md) | Running the `local` profile against native PostgreSQL/PostGIS and Kafka |
| [startup.md](startup.md) | Starting the stack, migrations, first-start backfill and health checks |
| [manual-e2e-checklist.md](manual-e2e-checklist.md) | Printable manual end-to-end checklist (AC 1-13, security, degraded modes, sign-off) |

## End-to-end flow

1. An organiser creates, edits, publishes, cancels or deletes an event. `EventService` decides the lifecycle type and, in the same transaction, `EventLifecycleOutboxWriter` writes a row to `event_outbox`.
2. `OutboxRelay` polls the outbox and sends each row to Kafka topic `raincheque.events.lifecycle.v1`, keyed by event id.
3. `EventLifecycleConsumer` (group `raincheque-location-projection`) reads the message and `EventLocationProjector` upserts the PostGIS table `event_location`, ignoring stale or duplicate versions.
4. When a row changes, the projector publishes `EventLocationChanged`. After the transaction commits, `RealtimeUpdateListener` builds an `EVENT_UPSERTED` or `EVENT_REMOVED` message and `StompRealtimeBroadcaster` sends it to `/topic/discovery/events`.
5. The browser applies the message if its version is newer than the one it holds, and refetches the REST snapshot after every reconnect.
6. Independently, the map queries `GET /api/v1/discovery/events` (viewport) or `/events/nearby` whenever the view or filters change. These read `event_location` and return only `PUBLISHED` events.

```mermaid
flowchart LR
    Org[Organiser / admin UI] -->|REST| ES[EventService]
    ES -->|same transaction| OB[(event_outbox)]
    OB --> RL[OutboxRelay]
    RL -->|raincheque.events.lifecycle.v1| K[(Kafka)]
    K --> C[EventLifecycleConsumer]
    C --> P[EventLocationProjector]
    P --> EL[(PostGIS event_location)]
    C -. failures .-> DLT[(lifecycle.v1.DLT)]
    P -->|after commit| RU[RealtimeUpdateListener]
    RU --> B[StompRealtimeBroadcaster]
    B -->|/topic/discovery/events| WS((Browser map))
    WS -->|GET /api/v1/discovery/...| DC[DiscoveryController]
    DC --> DS[DiscoveryService]
    DS --> EL
```

## Backend packages

| Package | Contents |
|---|---|
| `com.raincheque.messaging` | Lifecycle message and payload, validator, outbox entity and writer, `OutboxRelay`, `KafkaTopicConfig` |
| `com.raincheque.location` | `event_location` projection: consumer, projector, JDBC repository, query validator and service, backfill, `LocationProperties`, consumer error handling |
| `com.raincheque.discovery` | Public REST API: `DiscoveryController`, `DiscoveryService`, response DTOs |
| `com.raincheque.realtime` | STOMP config, read-only interceptor, connection limiter, after-commit listener, broadcasters |
| `com.raincheque.observability` | `CorrelationIdFilter`, Kafka health indicator, log masking |
| `com.raincheque.security` | `RateLimitFilter` (discovery limit added), `RestAuthErrorHandlers` (JSON 401/403) |
| `com.raincheque.config` | `SecurityConfig` (public GET discovery, WebSocket and API-docs permits; CORS with `X-Correlation-Id`), `CorsProperties`, `OpenApiConfig` |
| `com.raincheque.service.EventService` | Writes outbox rows on lifecycle changes |

The location module does not depend on the realtime module; it only publishes a Spring event.

## Feature flags

| Flag (env) | Default (`local`) | Switches on |
|---|---|---|
| `RAINCHEQUE_KAFKA_ENABLED` | `false` (`true`) | Topic creation and `OutboxRelay`. Without it, outbox rows accumulate unsent. |
| `RAINCHEQUE_LOCATION_ENABLED` | `false` (`true`) | Projection repository, projector, discovery REST API. With Kafka also on: the consumer, its error handler and the startup backfill. Needs PostGIS. |
| `RAINCHEQUE_REALTIME_ENABLED` | `false` (`true`) | WebSocket/STOMP endpoint and `StompRealtimeBroadcaster`. Broadcasting needs location (and Kafka for updates to arrive). |
| `RAINCHEQUE_REALTIME_SOCKJS_ENABLED` | `false` | Extra SockJS endpoint `<endpoint>-sockjs`. |
| `RAINCHEQUE_RATELIMIT_DISCOVERY_ENABLED` | `true` | Per-IP limit on `/api/v1/discovery/**` (60/min). |
| `raincheque.location.backfill-on-startup` | `true` | Enqueue all published events when `event_location` is empty. |

Frontend flags (Places search, live updates) are in [frontend.md](frontend.md). The plain `dev` profile (H2) leaves all three backend modules off, so the map has no data there.
