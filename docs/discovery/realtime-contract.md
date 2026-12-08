# Real-time discovery contract

The backend pushes public map changes to browsers so markers update without a page refresh. The channel is public and read-only. It is a hint to update the map. The REST snapshot (`/api/v1/discovery/...`, see [discovery-api.md](discovery-api.md)) stays the source of truth. Architecture overview: [README.md](README.md).

## Endpoint and topic

| Item | Value |
|---|---|
| Endpoint (native WebSocket) | `/ws` (`raincheque.realtime.endpoint`) |
| Endpoint (SockJS fallback) | `/ws-sockjs` (the native path plus `-sockjs`). **Off by default**; enable with `raincheque.realtime.sockjs-enabled=true` (env `RAINCHEQUE_REALTIME_SOCKJS_ENABLED`) |
| Topic | `/topic/discovery/events` |
| Broker | In-memory simple broker. One backend instance only (MVP). |
| Authentication | None. The endpoints are public and read-only, like the public discovery REST API. `SecurityConfig` derives the permits from `raincheque.realtime.endpoint`: `GET <endpoint>` and `GET <endpoint>/**` (the handshake is a GET upgrade; other methods need a JWT). `<endpoint>-sockjs` and `<endpoint>-sockjs/**` are permitted for all methods only when SockJS is enabled, because its xhr transports use POST. |
| Availability | Disabled unless `RAINCHEQUE_REALTIME_ENABLED=true`. The native permit is registered either way; when disabled there is no handler and the path returns 404. |

The endpoint is validated at startup: it must start with `/`, consist only of literal segments (`[A-Za-z0-9._~-]`, no `*`, `{}`, empty segments or trailing `/`), and must not be `/api` or under `/api/`. An invalid value stops the application.

The frontend uses native WebSocket only: `@stomp/stompjs` connects to `ws://host/ws` (`brokerURL`). The SockJS endpoint exists for other clients and stays off unless needed; a SockJS endpoint does not accept plain WebSocket clients on its own path, which is why it has a separate path.

### Read-only rules

`ReadOnlyStompInterceptor` runs on the inbound channel. Clients may CONNECT (also `STOMP`), SUBSCRIBE, UNSUBSCRIBE, DISCONNECT and send heartbeats. SUBSCRIBE is accepted only for the exact topic above. Wildcards, other `/topic/...` destinations, `/queue/...` and `/user/...` are rejected. SEND, ACK, NACK and transaction frames are rejected. A rejected frame makes the server send an ERROR frame and close the session. No application destination prefix is configured, so no `@MessageMapping` handler can receive client messages.

### Origins

The handshake checks the `Origin` header against `raincheque.realtime.allowed-origins` (explicit origins only; a `*` value stops startup). A browser from another origin gets 403. Requests with no `Origin` header (non-browser clients) are accepted. Two layers check the `Origin` header, in this order:

1. The Spring Security CORS filter, using `app.cors.allowed-origins`. A request whose `Origin` is not in that list gets 403 before the handshake runs.
2. The WebSocket handshake, using `raincheque.realtime.allowed-origins`.

An origin must pass both. Keep `raincheque.realtime.allowed-origins` a subset of `app.cors.allowed-origins` (the default is the same list). At startup the server logs a WARN for each realtime origin that is missing from the CORS list.

### Limits

| Limit | Value |
|---|---|
| Inbound STOMP message size | 8 KB |
| Outbound buffer per session | 512 KB (slow clients are disconnected) |
| Send time limit per message | 10 s |
| Time to first STOMP frame after the socket opens | 30 s |

| Broker heartbeat (outgoing and expected incoming) | 10000 ms (`raincheque.realtime.heartbeat-ms`) |
| Concurrent sessions per client IP | 5. See [Connection limit](#connection-limit) |

The REST rate limit (`RateLimitFilter`) does not apply to the WebSocket path; the per-IP connection limit does.

## Enabling

| Property | Environment variable | Default | Purpose |
|---|---|---|---|
| `raincheque.realtime.enabled` | `RAINCHEQUE_REALTIME_ENABLED` | `false` (`true` in the `local` profile) | Turns on the WebSocket endpoint and broadcasting. Needs `raincheque.location.enabled` and `raincheque.kafka.enabled`. |
| `raincheque.realtime.endpoint` | none | `/ws` | Endpoint path. |
| `raincheque.realtime.topic` | none | `/topic/discovery/events` | Topic, must start with `/topic/`. |
| `raincheque.realtime.allowed-origins` | none | `app.cors.allowed-origins` | Origins allowed to connect. |
| `raincheque.realtime.heartbeat-ms` | none | `10000` | STOMP heartbeat. |
| `raincheque.realtime.sockjs-enabled` | `RAINCHEQUE_REALTIME_SOCKJS_ENABLED` | `false` | Adds the SockJS endpoint `<endpoint>-sockjs`. |
| `raincheque.ratelimit.websocket.max-connections-per-ip` | `RAINCHEQUE_RATELIMIT_WS_MAX_CONNECTIONS_PER_IP` | `5` | Concurrent sessions per client IP (minimum 1). |

## Message

Every message has the same five keys. `null` values are sent as `null`, not omitted.

| Field | Type | Notes |
|---|---|---|
| `type` | string | `EVENT_UPSERTED` or `EVENT_REMOVED`. |
| `eventId` | number | Event id. |
| `version` | number | Event version. Same counter as `eventVersion` in the Kafka contract and `version` in the REST summary. |
| `occurredAt` | ISO-8601 UTC string | When the change was made. |
| `summary` | object or null | Public event summary for `EVENT_UPSERTED`. Always `null` for `EVENT_REMOVED`. |

Type mapping from the lifecycle message:

| Lifecycle type | Payload status | Wire type |
|---|---|---|
| `EVENT_PUBLISHED`, `EVENT_UPDATED` | `PUBLISHED` | `EVENT_UPSERTED` |
| `EVENT_PUBLISHED`, `EVENT_UPDATED` | anything else (`DRAFT`, `COMPLETED`, ...) | `EVENT_REMOVED` |
| `EVENT_CANCELLED` | any | `EVENT_REMOVED` |

`summary` has the same shape as `DiscoveryEventSummary` in the REST API. `distanceMeters` is always `null` here because there is no search origin.

Upsert:

```json
{
  "type": "EVENT_UPSERTED",
  "eventId": 42,
  "version": 3,
  "occurredAt": "2026-11-01T09:30:12.345678Z",
  "summary": {
    "id": 42,
    "version": 3,
    "title": "Summer Fest",
    "category": "Music",
    "venueName": "Grand Arena",
    "startTime": "2026-12-20T16:00:00Z",
    "endTime": "2026-12-20T19:00:00Z",
    "latitude": -33.9249,
    "longitude": 18.4241,
    "distanceMeters": null,
    "minPrice": 120.50,
    "detailsPath": "/events/42"
  }
}
```

Remove:

```json
{
  "type": "EVENT_REMOVED",
  "eventId": 42,
  "version": 4,
  "occurredAt": "2026-11-02T08:00:00.000000Z",
  "summary": null
}
```

## Serialisation (for implementers)

STOMP payloads are written by the WebSocket message converter, not the MVC converter. In Spring Boot 3.5.14, `WebSocketMessagingAutoConfiguration.WebSocketMessageConverterConfiguration` (active when `@EnableWebSocketMessageBroker` is used) registers a `MappingJackson2MessageConverter` built from Boot's auto-configured `ObjectMapper`, with JSON as the default content type. That mapper disables `WRITE_DATES_AS_TIMESTAMPS`, so `Instant` fields are ISO-8601 strings, the same as the REST API.

Do not create a separate `ObjectMapper`, and do not override `configureMessageConverters` in the realtime config. Send `DiscoveryEventUpdate` objects through `SimpMessagingTemplate.convertAndSend`. Tests that check the JSON must disable `WRITE_DATES_AS_TIMESTAMPS` (`Jackson2ObjectMapperBuilder.json().featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build()`, as `DiscoveryEventUpdateTest` does) or use Boot's auto-configured `ObjectMapper`. `Jackson2ObjectMapperBuilder` alone writes `Instant` as a number, because Boot turns that feature off separately. A plain `new ObjectMapper().registerModule(new JavaTimeModule())` writes numeric timestamps.

## Client rules

- Keep the last known `version` for each `eventId`. Apply a message only if its `version` is higher. Ignore lower versions.
- For an equal version, `EVENT_REMOVED` wins over `EVENT_UPSERTED`.
- Ignore upserts for events outside the current map area or filters. A removal for an unknown id is harmless.
- When the socket reconnects, refetch the current map snapshot over HTTP. Messages sent while disconnected are lost, and the server does not replay them. See [Reconnect](#reconnect).
- If the socket is unavailable, the map keeps working from HTTP snapshots. Show a degraded-state indication.

## Reconnect

The broker is in memory and has no history, so a client that was disconnected cannot catch up from the socket. On every reconnect after the first connect, the client must:

1. Re-subscribe to `/topic/discovery/events` (stompjs does this on each connect).
2. Refetch the REST snapshot for its current bounds and filters, even if the bounds are unchanged. Removals missed while disconnected show up as events missing from the snapshot; missed upserts are in it.
3. Keep its per-event version map and merge the snapshot versions into it, higher value winning. Versions never decrease on the server, so keeping a higher version is always safe, and it keeps a late older upsert from bringing back an event removed during the outage.

Messages that arrive while the refetch is in flight are applied to the current items; the snapshot response then replaces the items. The web client's implementation is described in [frontend.md](frontend.md#reconnect).

## What is never sent

Messages carry only the public summary fields above, or only id and version for removals. No description, metadata, image URLs, ticket quantities, organiser or attendee data, and no internal ids beyond the event id.

## Ordering and when a message is sent

A message is sent only after the location projection has been updated and committed. A client that refetches on receipt sees the change. The trigger is the location projector, not a second Kafka consumer, because a separate consumer group (`raincheque-realtime`) would run independently of the projector and could broadcast before the projection changed. Duplicate or stale Kafka messages are ignored by the projector and are not broadcast.

Mechanism: `EventLocationProjector.apply` is `@Transactional`. When the upsert changes a row it publishes a Spring event, `com.raincheque.location.EventLocationChanged` (eventId, version, lifecycle type, status, occurredAt). `RealtimeUpdateListener` (`@TransactionalEventListener(phase = AFTER_COMMIT)`, active when both `raincheque.realtime.enabled` and `raincheque.location.enabled` are true) builds the `DiscoveryEventUpdate` and passes it to a `RealtimeBroadcaster`. For an upsert it loads the public summary with `DiscoveryService.findPublishedEvent`; if that is empty it sends `EVENT_REMOVED` instead. Errors in the listener are logged and never reach the Kafka consumer, so broadcasting never causes retries or dead-lettering. The location module does not depend on the realtime module.

Because the simple broker is in memory, run one backend instance. Multiple instances would need an external broker relay.

## Broadcaster

`RealtimeBroadcasterConfig` registers exactly one `RealtimeBroadcaster`. The choice depends only on `raincheque.realtime.enabled`:

| `raincheque.realtime.enabled` | Bean | Behaviour |
|---|---|---|
| `true` | `StompRealtimeBroadcaster` | Sends to the topic with `SimpMessagingTemplate.convertAndSend(topic, update)`. The same property loads `RealtimeWebSocketConfig`, which provides the template. |
| anything else, or not set | `LoggingRealtimeBroadcaster` | Logs at DEBUG and sends nothing. |

The second condition is the exact negation of the first, so the two beans never coexist and one always exists. Neither bean uses `@ConditionalOnMissingBean`, so the result does not depend on registration order. A test that needs to capture broadcasts while realtime is enabled must mark its own broadcaster `@Primary` (see `LocationKafkaProjectionContainerTest`).

Sending is best-effort. A `MessagingException` (or any other runtime exception) from the template is logged at WARN with the event id and version, counted, and not thrown to the caller.

### Metrics

| Meter | Tags | Meaning |
|---|---|---|
| `raincheque.realtime.broadcast` (counter) | `type` = `upserted` or `removed`; `outcome` = `sent` or `failed` | One increment per `broadcast` call. `sent` means the broker accepted the message, not that any client received it. |

The counters are registered in the application's `MeterRegistry`, or in a private `SimpleMeterRegistry` if none exists (same pattern as `raincheque.location.projection`).

### Size guard

Before sending, the broadcaster serialises the update with the template's own message converter and logs a WARN if the payload is over 4 KB (`PAYLOAD_WARN_BYTES`). The upsert example above is about 350 bytes and the removal about 110. The guard is advisory: the message is still sent. It exists to catch a change that adds heavy fields (description, images) to `DiscoveryEventSummary`. The cost is one extra serialisation per update, which is small at the rate events change. If the size cannot be measured, the check is skipped.

## Connection limit

Each client IP may hold at most **5** concurrent WebSocket sessions (`raincheque.ratelimit.websocket.max-connections-per-ip`, env `RAINCHEQUE_RATELIMIT_WS_MAX_CONNECTIONS_PER_IP`). A handshake beyond the limit is refused with HTTP **429** and no upgrade. If concurrent handshakes race past the check, the extra session is closed with code 1008 (policy violation). A slot is freed when its session closes, normally or not. Clients should back off before reconnecting. The IP is resolved the same way as for the REST rate limit.
