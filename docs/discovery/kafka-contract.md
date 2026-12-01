# Event lifecycle Kafka contract (Phase 1)

The backend publishes a message whenever a published event is created in public view, changed, or withdrawn. Consumers (the discovery service in Phase 2) use these messages to keep their own copy of public event data.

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

## Delivery guarantees

The service uses a transactional outbox. `EventService` writes the event change and a row in `event_outbox` in the same database transaction (after `flush()` so the new version is known). If the transaction rolls back, no row exists. `OutboxRelay` polls unsent rows and sends them to Kafka.

- Delivery is at-least-once. If the relay sends a message but fails before marking the row published, the message is sent again. Consumers must tolerate duplicates.
- Order is kept by three things: rows are read in outbox id order, the relay stops its batch at the first failure, and the key sends all messages of an event to one partition. The producer uses `acks=all`.
- The relay only runs when `raincheque.kafka.enabled=true`. With Kafka disabled, rows still accumulate in `event_outbox` and are sent once it is enabled.

## Producer retry

The relay retries failed rows on every poll (default every 1000 ms). Each failure increments `attempts` and stores a `last_error` string, cut to 1000 characters. A send waits up to 10 seconds for the broker acknowledgement.

Open items:

- There is no maximum attempt cap. A row that always fails blocks all later rows.
- Published rows are never pruned, so `event_outbox` grows without limit.

## Consumer retry and dead-letter strategy (Phase 2)

Not implemented yet. Planned behaviour:

1. Validate first: parse JSON, check `schemaVersion`, and check required fields (`messageId`, `eventId`, `eventType`, `eventVersion`, `occurredAt`, `payload.id`, `payload.title`, `payload.status`, and `payload.id == eventId`). An invalid message goes straight to the DLT without retries.
2. For processing failures (for example a database outage), retry a bounded number of times with backoff, for example 3 retries with exponential delay starting at 1 second.
3. After retries are exhausted, publish the original message to `raincheque.events.lifecycle.v1.DLT` with headers for the source topic, partition, offset and exception, then commit the offset so the partition keeps moving.
4. Alert on DLT growth. Replay is a manual operation after the cause is fixed.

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

## Known gap

The `prod` profile uses `ddl-auto: validate`. It needs a database migration for `events.version`, `venues.latitude`, `venues.longitude` and the `event_outbox` table before Kafka publishing works there. This is planned for Phase 2.
