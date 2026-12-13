# PostgreSQL migrations

Flyway migrations for PostgreSQL/PostGIS. Flyway runs in the `local` and `prod` profiles. It is disabled for default, `dev` (H2) and `test`.

## Layout

| Location | Used by | Contents |
|---|---|---|
| `db/migration/postgresql` (this folder) | `local`, `prod`, container tests | Schema migrations |
| `db/seed/postgresql` | `local`, `JdbcEventLocationRepositoryContainerTest` | Local seed data only. Never in prod. |

| Migration | Location | Purpose |
|---|---|---|
| `V1__baseline_schema.sql` | migration | Tables for every JPA entity (users, venues, events, ticket_tiers, bookings, tickets, ticket_batch_jobs, payments, event_outbox). Must satisfy `ddl-auto: validate`. |
| `V2__seed_reference_data.sql` | seed | Local seed data (users, venues with coordinates, events, tiers, sample bookings/tickets), ported from `data.sql`. |
| `V3__event_location_projection.sql` | migration | PostGIS extension, `event_location` read projection, GiST and status/start indexes. No JPA entity; accessed with JDBC. |
| `V4__event_location_geometry_index.sql` | migration | GiST expression index on `(location::geometry)` for map-bounds (viewport) queries. |
| `V5__outbox_correlation_id.sql` | migration | Nullable `event_outbox.correlation_id` (request correlation ID, sent as the Kafka `correlationId` header). |
| `V6__event_admin_assignments.sql` | migration | `event_admin_assignments` (event_id, user_id, assigned_by, assigned_at): which VENUE_ADMIN users may manage and scan tickets for an event. Cascades on event/user delete. |

V2 was moved from this folder to `db/seed/postgresql` without changing its content. Flyway checksums depend on content, not location, and the `local` profile lists both folders, so a local database that already applied V1–V5 still validates. Prod lists only this folder, so V2 is never applied there; a fresh prod database records V1, V3, V4, V5.

Version numbers are shared across both folders. Never reuse a number in either.

Existing prod database without `flyway_schema_history`: see `DEPLOYMENT.md` section 5 for which `baselineVersion` to use.

## Writing a new migration (checklist)

1. **Next version number.** Take the highest `V<n>` across `db/migration/postgresql` and `db/seed/postgresql` and add 1. Name it `V<n>__short_description.sql` (double underscore). Schema changes go here; seed data goes in `db/seed/postgresql`.
2. **Never edit an applied migration.** Any change, even whitespace, changes the checksum and fails validation on every database that applied it. Add a new migration instead.
3. **Check it against PostGIS.** Run it on PostgreSQL 17 + PostGIS 3.5 (start the backend with the `local` profile, or run `mvn test -Dtest="*ContainerTest"` where Docker is available). H2 syntax does not work here.
4. **Update the entity.** If the migration changes a table mapped by JPA, change the entity in the same commit (and the reverse).
5. **`ddl-auto: validate` must pass.** Start with the `local` profile; Hibernate fails on startup if the schema and entities disagree. `LocationKafkaProjectionContainerTest` also checks this in CI.
6. Prod applies it automatically on the next deploy. Make it safe for a live table (avoid long locks; add nullable columns, backfill separately).
