-- Correlation ID of the HTTP request that wrote the outbox row. OutboxRelay sends it as the Kafka
-- record header "correlationId" so consumer logs can be matched to the originating request.
-- Nullable: rows written outside a request (backfill, schedulers) and rows created before V5 have none.
ALTER TABLE event_outbox ADD COLUMN correlation_id VARCHAR(64);
