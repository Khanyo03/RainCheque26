# PostgreSQL migrations

Flyway migrations for PostgreSQL/PostGIS live here. Flyway only runs when `spring.flyway.enabled=true` (the `local` profile). It is disabled for default, `dev` (H2), `test` and `prod`.

| Migration | Purpose |
|---|---|
| `V1__baseline_schema.sql` | Tables for every JPA entity (users, venues, events, ticket_tiers, bookings, tickets, ticket_batch_jobs, payments, event_outbox). Must satisfy `ddl-auto: validate`. |
| `V2__seed_reference_data.sql` | Local seed data (users, venues with coordinates, events, tiers, sample bookings/tickets), ported from `data.sql`. |
| `V3__event_location_projection.sql` | PostGIS extension, `event_location` read projection, GiST and status/start indexes. No JPA entity; accessed with JDBC. |
| `V4__event_location_geometry_index.sql` | GiST expression index on `(location::geometry)` for map-bounds (viewport) queries. |
| `V5__outbox_correlation_id.sql` | Nullable `event_outbox.correlation_id` (request correlation ID, sent as the Kafka `correlationId` header). Apply manually in prod before deploying. |

## Adding a migration
1. Create `V<next>__short_description.sql` (double underscore). Never edit an applied migration; add a new one.
2. If you change a JPA entity, add the matching DDL so `ddl-auto: validate` still passes.
3. Run the app with the `local` profile; Flyway applies pending migrations on startup.
