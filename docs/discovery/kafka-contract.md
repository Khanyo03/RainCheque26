# Event lifecycle Kafka contract

The backend publishes a message whenever an event becomes public, changes while public, or is withdrawn. The location projection consumer (`EventLifecycleConsumer`) uses these messages to keep its own copy of public event data in `event_location`. Architecture overview: [README.md](README.md).

## Topics

| Item | Value |
|---|---|
| Topic | `raincheque.events.lifecycle.v1` |
| Message key | Event id as a string (for example `"42"`) |
| Partitions | 3 |
| Replication factor | 1 locally |
| Retention | 7 days (`retention.ms` = 604800000) |
| Dead-letter topic | `raincheque.events.lifecycle.v1.DLT` (1 partition, replication 1) |

All messages for one event share a key, so they land in one partition and are consumed in order. Order across different events is not guaranteed. Topics are created by `KafkaTopicConfig` when Kafka is enabled. Both values and keys are UTF-8 strings (the value is JSON).

## Message envelope

| Field | Type | Notes |
|---|---|---|
| `messageId` | UUID string | Unique per message. Use for duplicate detection. |
| `eventId` | number (Long) | Id of the event. Equals the Kafka key and `payload.id`. |
| `eventType` | string | `EVENT_PUBLISHED`, `EVENT_UPDATED` or `EVENT_CANCELLED`. |
| `eventVersion` | number (Long) | Value of the event's JPA `@Version` at the time of the change. |
| `occurredAt` | ISO-8601 UTC string | When the message was created. |
| `schemaVersion` | number | Currently `1`. |
| `payload` | object | Public event fields, below. |

## Payload

| Field | Type | Notes |
|---|---|---|
| `id` | number (Long) | Event id. |
| `title` | string | Required, not blank. |
| `category` | string or null | |
| `venueName` | string or null | Null when the event has no venue. |
| `address` | string or null | Venue address, city and country joined with `", "`. Blank parts are skipped. |
| `latitude` | number or null | From the venue. |
| `longitude` | number or null | From the venue. |
| `startDate` | ISO-8601 UTC string or null | |
| `endDate` | ISO-8601 UTC string or null | |
| `ticketPrice` | number or null | Lowest price among active ticket tiers. Null when there are none. |
| `status` | string | `DRAFT`, `PUBLISHED`, `CANCELLED` or `COMPLETED`. Required. |

The payload never carries the description, metadata, image URLs, ticket quantities or any user data.

Example:

```json
{
  "messageId": "0b6f0d1e-6d5a-4c53-9a8e-7f3f8f2f9c11",
  "eventId": 42,
  "eventType": "EVENT_PUBLISHED",
  "eventVersion": 1,
  "occurredAt": "2026-11-01T09:30:12.345678Z",
  "schemaVersion": 1,
  "payload": {
    "id": 42,
    "title": "Summer Fest",
    "category": "Music",
    "venueName": "Grand Arena",
    "address": "1 Main Road, Cape Town, South Africa",
    "latitude": -33.9249,
    "longitude": 18.4241,
    "startDate": "2026-12-20T16:00:00Z",
    "endDate": "2026-12-20T19:00:00Z",
    "ticketPrice": 120.50,
    "status": "PUBLISHED"
  }
}
```

## Message type rules

| Previous status | New status | Message | Payload status |
|---|---|---|---|
| not `PUBLISHED` | `PUBLISHED` | `EVENT_PUBLISHED` | `PUBLISHED` |
| `PUBLISHED` | `PUBLISHED` (content edit) | `EVENT_UPDATED` | `PUBLISHED` |
| `PUBLISHED` | `CANCELLED` | `EVENT_CANCELLED` | `CANCELLED` |
| `PUBLISHED` | `DRAFT` or `COMPLETED` | `EVENT_UPDATED` | the new status |
| `PUBLISHED`, event deleted | (row removed) | `EVENT_CANCELLED` with `eventVersion` = last version + 1 | `PUBLISHED` (state before delete) |
| draft created, draft edited, draft deleted, `DRAFT` to `CANCELLED` | any | no message | n/a |

Consumers must treat any `EVENT_UPDATED` whose payload status is not `PUBLISHED` as "remove from public listings".

## Versioning and ordering on the consumer side

`Event` uses a JPA `@Version` column. Every change increments it, and the message carries the incremented value (a delete uses version + 1 because no further update happens).

- Apply a message only if its `eventVersion` is higher than the last version applied for that `eventId`. Ignore the rest.
- Use `messageId` to detect duplicates. Keep processed ids at least as long as topic retention.
- Check `schemaVersion` first. Reject versions the consumer does not know.

## Compatibility policy

- `schemaVersion` stays `1` on `raincheque.events.lifecycle.v1`. Changes within v1 are **additive only**: new optional fields may be added to the envelope or payload. Existing fields are never removed, renamed, retyped or given a new meaning.
- Consumers must ignore unknown fields. `EventLifecycleConsumer` does (`FAIL_ON_UNKNOWN_PROPERTIES` disabled).
- A breaking change needs a new topic (`raincheque.events.lifecycle.v2`) with `schemaVersion` `2`. Publish to both topics until every consumer has moved, then retire v1. The validator rejects an unknown `schemaVersion` and sends the record to the DLT.
- Any new payload field must pass the privacy rules in [privacy-review.md](privacy-review.md). The envelope and payload key sets are pinned in `DiscoveryPrivacyContractTest`, so adding a field means updating that test on purpose.

## Delivery guarantees

The service uses a transactional outbox. `EventService` writes the event change and a row in `event_outbox` in the same database transaction (after `flush()` so the new version is known). If the transaction rolls back, no row exists. `OutboxRelay` polls unsent rows and sends them to Kafka.

- Delivery is at-least-once. If the relay sends a message but fails before marking the row published, the message is sent again. Consumers must tolerate duplicates.
- Order is kept by three things: rows are read in outbox id order, the relay stops its batch at the first failure, and the key sends all messages of an event to one partition. The producer uses `acks=all`.
- The relay only runs when `raincheque.kafka.enabled=true`. With Kafka disabled, rows still accumulate in `event_outbox` and are sent once it is enabled.

## Producer retry

Each poll reads at most 100 unsent rows (`published_at IS NULL`, ordered by id). The relay retries failed rows on every poll (default every 1000 ms, fixed delay). Each failure increments `attempts` and stores a `last_error` string, cut to 1000 characters. A send waits up to 10 seconds for the broker acknowledgement.

`attempts` is a diagnostic counter only (`INTEGER NOT NULL DEFAULT 0`); the relay never reads it.

## Correlation ID

`EventLifecycleOutboxWriter` stores the request's MDC `correlationId` (from `X-Correlation-Id`, see [discovery-api.md](discovery-api.md#correlation-id)) in `event_outbox.correlation_id`. The relay sends it as the Kafka record header `correlationId` (UTF-8) when it matches `^[A-Za-z0-9-]{8,64}$`; otherwise the record has no header. The consumer re-validates the header and puts it in the MDC while projecting, so producer and consumer log lines share the ID. Rows written outside a request (the startup backfill) have no ID.

Open items:

- There is no maximum attempt cap. A row that always fails blocks all later rows.
- Published rows are never pruned, so `event_outbox` grows without limit.

## Location projection consumer

`EventLifecycleConsumer` (package `com.raincheque.location`) reads the lifecycle topic with consumer group `raincheque-location-projection` and `auto-offset-reset: earliest`. It loads only when both `raincheque.location.enabled=true` and `raincheque.kafka.enabled=true`. Offsets are committed by the container after each record is processed or sent to the DLT.

`EventLocationProjector` applies each message to the `event_location` table:

- The upsert is `INSERT ... ON CONFLICT (event_id) DO UPDATE ... WHERE event_location.event_version < EXCLUDED.event_version`. A duplicate (same version) or stale (lower version) message changes no rows and is logged at DEBUG. This makes the consumer idempotent without a separate `messageId` store.
- `EVENT_CANCELLED` does not delete the row. It stores status `CANCELLED` with the message version, so a late `EVENT_PUBLISHED` or `EVENT_UPDATED` with a lower version is still rejected.
- `EVENT_UPDATED` stores the payload status as given. Rows with status other than `PUBLISHED` are kept but excluded from discovery queries.
- Coordinates that are missing, only half present, or out of range are stored as null, with no `location` point. Such events are kept but not found by spatial queries.
- A payload without `startDate` is invalid because `start_time_utc` is required.

### Versioning and stale messages

The projector compares the message `eventVersion` with the version stored for that `eventId`:

| Case | Result |
|---|---|
| No row for the event yet | Inserted, whatever the version. |
| Message version higher than stored | Applied (row replaced). |
| Message version equal to stored | Duplicate. Ignored. |
| Message version lower than stored | Stale (out of order). Ignored. |

An ignored message is a normal outcome. `EventLocationProjector.apply` returns `ProjectionOutcome.IGNORED_STALE_OR_DUPLICATE` instead of throwing, so the message is not retried, not sent to the DLT, and its offset is committed. Applied messages return `ProjectionOutcome.APPLIED`.

The Micrometer counter `raincheque.location.projection` counts both outcomes with tag `outcome=applied` or `outcome=ignored` (visible at `/actuator/metrics/raincheque.location.projection` if that endpoint is exposed). A steady rise in `ignored` is expected after redeliveries or a DLT replay. A sudden spike can point to a producer resending old versions.

## Consumer retry and dead-letter strategy

Configured in `LocationKafkaConfig` with a Spring Kafka `DefaultErrorHandler`:

1. Invalid messages are not retried. This covers values that are not valid JSON for schema v1 (`InvalidLifecycleMessageException`) and validation failures (`IllegalArgumentException`, for example an unknown `schemaVersion`, missing required fields, `payload.id != eventId`, or a missing `startDate`). They go straight to the DLT.
2. Other failures (for example a database outage) are retried 3 times with exponential backoff: 1 s, 2 s, 4 s.
3. After retries, `DeadLetterPublishingRecoverer` publishes the original record to `raincheque.events.lifecycle.v1.DLT` with the standard `kafka_dlt-*` headers (source topic, partition, offset, exception class and message). Then the offset is committed and the partition keeps moving.
4. Alert on DLT growth. Replay is manual after the cause is fixed. Replaying is safe because the upsert is versioned.

## Startup backfill

When the location module and Kafka are both enabled, `LocationBackfillRunner` runs on `ApplicationReadyEvent`. If `event_location` is empty, it writes an `EVENT_PUBLISHED` outbox row for every event currently `PUBLISHED` (100 per transaction), so existing events reach the projection through the normal outbox and Kafka path. If the table already has rows it does nothing. A failure is logged and does not stop startup. Turn it off with `raincheque.location.backfill-on-startup=false`.

## Time zone assumption

Event start and end times are stored as `LocalDateTime` with no zone. They are read in the zone set by `raincheque.events.time-zone` (default `Africa/Johannesburg`) and sent as UTC instants. For example, 2026-12-20 18:00 becomes `2026-12-20T16:00:00Z`. Changing the zone changes the instants sent for events written afterwards.

## Configuration

| Property | Environment variable | Default | Purpose |
|---|---|---|---|
| `raincheque.kafka.enabled` | `RAINCHEQUE_KAFKA_ENABLED` | `false` | Turns on topic creation and the outbox relay. |
| `spring.kafka.bootstrap-servers` | `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Broker address. |
| `raincheque.events.time-zone` | `RAINCHEQUE_EVENTS_TIME_ZONE` | `Africa/Johannesburg` | Zone used to convert event times to UTC. |
| `raincheque.kafka.topic.lifecycle` | none | `raincheque.events.lifecycle.v1` | Topic name. |
| `raincheque.kafka.topic.lifecycle-dlt` | none | `raincheque.events.lifecycle.v1.DLT` | Dead-letter topic name. |
| `raincheque.kafka.outbox.poll-interval-ms` | none | `1000` | Relay polling delay. |
| `raincheque.kafka.outbox.send-timeout-seconds` | none | `10` | Wait for broker acknowledgement. |
| `raincheque.location.enabled` | `RAINCHEQUE_LOCATION_ENABLED` | `false` | Turns on the projection repository, projector, and (with Kafka) consumer and backfill. Needs PostgreSQL with PostGIS. |
| `raincheque.location.backfill-on-startup` | none | `true` | Enqueue published events at startup when the projection is empty. |

## Running locally

`docker/docker-compose.yml` starts a single-node Kafka (`apache/kafka:3.9.0`) with two listeners.

- Inside Docker the backend container connects to `kafka:19092`. The compose file sets `KAFKA_BOOTSTRAP_SERVERS=kafka:19092` and `RAINCHEQUE_KAFKA_ENABLED=true` for it.
- On the host (for example the backend run from an IDE) use `localhost:9092`.

```
docker compose -f docker/docker-compose.yml up -d kafka
set RAINCHEQUE_KAFKA_ENABLED=true
set KAFKA_BOOTSTRAP_SERVERS=localhost:9092
```

Then start the backend and read the topic from the broker container, for example:

```
docker exec rain-cheque-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic raincheque.events.lifecycle.v1 --from-beginning --property print.key=true
```

## Schema

Flyway creates the tables in every PostgreSQL profile (`local` and `prod`): `event_outbox` in V1, `event_location` in V3, its geometry index in V4 and `event_outbox.correlation_id` in V5. Hibernate only validates (`ddl-auto: validate`). See [startup.md](startup.md).
