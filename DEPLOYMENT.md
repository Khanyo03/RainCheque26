# Rain Cheque — Deployment Readiness & Go-Live Guide

This document assesses how close Rain Cheque is to a production deployment on a `.co.za` domain and lays out the remaining steps. It reflects the current state of the repository (prod Spring profile, Dockerfiles, and Kubernetes manifests).

## Summary

The deployment scaffolding is in good shape, but nothing is provisioned yet and several production-blocking gaps remain. You are further along on artifacts than on an actual running deployment.

- Artifacts present: ~60–70%
- Provisioned/running in production: none yet
- Realistic effort once a host is chosen: a few focused days

## What Is Already in Place

- **Production Spring profile** (`application-prod.yml`): PostgreSQL via environment variables, `ddl-auto: validate`, `open-in-view: false`, hidden error messages, H2 console disabled, tuned HikariCP pool.
- **Containerization**: multi-stage Dockerfiles for the backend (non-root user, JRE-alpine runtime) and the frontend (Vite build served by nginx).
- **Kubernetes manifests** under `k8s/`: namespace, configmap, secrets, backend deployment, frontend deployment, ingress.
- **Health endpoint** suitable for liveness/readiness probes.
- **Payments**: Paystack integration (Paystack supports South Africa) with verify-on-return working locally.

## Production-Blocking Gaps

### 1. Host and domain not yet chosen or provisioned
This is the biggest open decision and it drives everything else. Options:
- Single VM running `docker compose` (simplest, cheapest).
- Managed Kubernetes (the existing manifests target this).
- A PaaS such as Render, Railway, or Fly (least ops; would diverge from the k8s manifests).

For the domain: register the `.co.za` name through a ZACR-accredited registrar, then point DNS at the chosen host.

### 2. TLS and real hostname
The ingress is hardcoded to `host: raincheque.local` with no TLS section. Production needs the real domain and HTTPS (cert-manager + Let's Encrypt on Kubernetes, or the provider's certificate mechanism).

### 3. CORS
`app.cors.allowed-origins` defaults to `http://localhost:5173,http://localhost:3000`. Set `APP_CORS_ALLOWED_ORIGINS` on the backend service (see the CORS section below), otherwise the browser blocks the frontend from calling the API.

## CORS

- Set `APP_CORS_ALLOWED_ORIGINS` on the backend to the exact deployed frontend origin, for example `https://raincheque-frontend.onrender.com`. List several origins comma-separated, with no trailing slash: `https://raincheque-frontend.onrender.com,https://www.example.co.za`.
- `raincheque.realtime.allowed-origins` (WebSocket handshake) defaults to the same list. Override it only to narrow it; every realtime origin must also be in the CORS list, and the server logs a WARN at startup for any that is not.
- Startup fails if an entry is `*`, contains a wildcard, has a path, query or trailing slash, or is not `http(s)://host[:port]`. Blank entries and surrounding spaces are ignored. In the `prod` profile an empty list also fails startup, and an `http://` origin other than localhost logs a WARN.
- Allowed request headers: `Authorization`, `Content-Type`, `Accept`, `X-Requested-With`, `X-Correlation-Id`. Exposed response headers: `Content-Disposition`, `X-Correlation-Id`. Credentials (cookies) are not allowed; the JWT is sent in the `Authorization` header.

Common mistakes:
- A trailing slash (`https://raincheque-frontend.onrender.com/`). The browser sends the Origin without it, so it never matches.
- The backend URL instead of the frontend URL.
- `http://` instead of `https://`, or a missing non-default port (`http://localhost:5173`, not `http://localhost`).
- `*`. It is rejected; list the origins explicitly.

### 4. Secrets hygiene
The repository `.env` contains real-looking JWT, QR, database, and Paystack values.
- Confirm `.env` is gitignored.
- Rotate any secret that has been committed.
- Populate production secrets via `k8s/secrets.yml` (currently placeholders) or the host's secret store — never in the repository.

### 5. Production database and schema
The `prod` profile runs Flyway on startup with `locations: classpath:db/migration/postgresql` (V1 schema, V3–V5 PostGIS projection, indexes, outbox `correlation_id`). Hibernate then runs `ddl-auto: validate` against that schema. The local seed data (`db/seed/postgresql/V2__seed_reference_data.sql`) is not in the prod location, so it is never applied. `flyway clean` is disabled.

Production needs:
- A managed PostgreSQL instance with PostGIS available. V3 runs `CREATE EXTENSION IF NOT EXISTS postgis`, so the database user needs permission to create it, or a superuser must create it beforehand.
- **Empty database:** nothing else. The first start applies V1, V3, V4, V5 (V2 is absent from prod by design; Flyway does not require contiguous versions).
- **Existing database without `flyway_schema_history`** (created by hand or by Hibernate): on the first start only, set `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` and `SPRING_FLYWAY_BASELINE_VERSION` to the last migration whose changes are already present, then remove both variables:

  | Existing schema has | Baseline version | Flyway then applies |
  |---|---|---|
  | Core tables only (no `event_location`) | `2` | V3, V4, V5 |
  | `event_location` + `idx_event_location_geo`, no `idx_event_location_geom` | `3` | V4, V5 |
  | V4 index, no `event_outbox.correlation_id` | `4` | V5 |
  | `event_outbox.correlation_id` (V5 applied by hand) | `5` | nothing |

  The core tables must match V1 (and the JPA entities), otherwise `ddl-auto: validate` fails on startup. Take a backup first.
- **Rollback:** set `SPRING_FLYWAY_ENABLED=false` to return to the previous behaviour (no migrations on startup); the schema must then be kept current by hand from the files in `db/migration/postgresql`. Flyway does not undo applied migrations.
- `database/init/01-schema.sql` and `02-seed-data.sql` are legacy H2-era files. Do not apply them to PostgreSQL.

### 6. Real-money payments
- Switch to Paystack **live** API keys.
- Fix `PAYSTACK_WEBHOOK_SECRET` — Paystack signs webhooks with your secret key, not a `pk_` value.
- Implement webhook-based fulfillment as the source of truth (verify-on-return alone misses users who close the tab before redirect).
- Point the callback and webhook URLs at the `.co.za` domain in the Paystack dashboard.

### 7. Email delivery
Ticket emails currently target `localhost:25`. Production needs a real SMTP provider.

### 8. Frontend build configuration
The production frontend image must be built with `VITE_API_BASE_URL=https://<your-domain>.co.za/api/v1`.

#### Frontend build args (Docker / Render)
Vite inlines `VITE_*` values at build time, so they must be supplied when the image is built, not at runtime. `frontend/RAIN-CHEQUE/Dockerfile` accepts these build args: `VITE_API_BASE_URL`, `VITE_GOOGLE_MAPS_API_KEY`, `VITE_GOOGLE_MAPS_MAP_ID`, `VITE_MAP_DEFAULT_LAT`, `VITE_MAP_DEFAULT_LNG`, `VITE_MAP_DEFAULT_ZOOM`, `VITE_PLACES_ENABLED`, `VITE_REALTIME_ENABLED`, `VITE_REALTIME_URL`. On Render, set them as environment variables on the Docker service (Render passes them to the build as build args). Unset values fall back to defaults (all variables: [docs/discovery/environment-variables.md](docs/discovery/environment-variables.md)). Without a maps key the discovery page shows "Maps key not configured".

The Maps key is a public browser key. Restrict it by HTTP referrer (including the deployed origin) and to the Maps JavaScript API (plus Places API (New) if `VITE_PLACES_ENABLED=true`). Use a real Map ID in production instead of the `DEMO_MAP_ID` fallback. Full setup, quotas, rotation and verification steps: [docs/discovery/google-maps-key.md](docs/discovery/google-maps-key.md).

## JWT Settings and One-Time Re-Login

Tokens are validated for signature, expiry, issuer, audience and token type. Settings (in `application.yml`, overridable by env):

| Property | Env var | Default | Purpose |
|---|---|---|---|
| `app.jwt.clock-skew-seconds` | `APP_JWT_CLOCK_SKEW_SECONDS` | `30` | Tolerance for `exp`/`iat`/`nbf` clock differences |
| `app.jwt.issuer` | `APP_JWT_ISSUER` | `raincheque-api` | `iss` set on issue, required on parse |
| `app.jwt.audience` | `APP_JWT_AUDIENCE` | `raincheque-web` | `aud` set on issue, required on parse |

Every token also carries `token_type` (`access` or `refresh`). Only access tokens authenticate API requests; only refresh tokens are accepted by `POST /api/v1/auth/refresh`.

**One-time effect of this release:** tokens issued before it have no `iss`, `aud` or `token_type`, so they are rejected. Signed-in users get a 401 on their next protected request and must log in again once. Changing the issuer, audience or JWT secret later has the same effect.

Unauthenticated requests to protected routes now return **401** (previously 403). Authenticated users without the required role still get **403**. Both use the standard error JSON.

## Non-Blocking Follow-Ups

- `findConfirmedBookingsByEventId` does not actually filter by status (Spring Data ignores the "Confirmed" subject), so batch generation would process all bookings for an event.
- The `user@example.com` seed row has a malformed bcrypt hash (trailing `.`), so that account cannot log in.
- Consider a CI/CD pipeline to build images, run tests, and deploy on merge.

## Go-Live Checklists by Hosting Choice

### Option A — Single VM + docker-compose
1. Provision a VM; install Docker and Docker Compose.
2. Register the `.co.za` domain; point an A record at the VM.
3. Add a TLS-terminating reverse proxy (Caddy or Traefik, or nginx + certbot).
4. Create a production `.env` on the host (not in git) with real secrets and live Paystack keys.
5. Set the production CORS origin and `VITE_API_BASE_URL`.
6. Provision PostgreSQL with PostGIS; Flyway creates the schema on first start (see section 5 for existing databases).
7. Configure SMTP for ticket email.
8. `docker compose up -d --build`; verify `/actuator/health`.
9. Configure Paystack webhook/callback URLs; test a live transaction.

### Option B — Managed Kubernetes
1. Provision a cluster and a managed PostgreSQL instance.
2. Register the `.co.za` domain; point DNS at the ingress load balancer.
3. Update `k8s/ingress.yml` with the real host and a TLS section; install cert-manager for Let's Encrypt.
4. Fill `k8s/secrets.yml` with real secrets and live Paystack keys.
5. Set the production CORS origin; build the frontend image with the correct `VITE_API_BASE_URL`.
6. Make PostGIS available on the managed database; Flyway creates the schema on first start (see section 5 for existing databases).
7. Configure SMTP for ticket email.
8. Add liveness/readiness probes to the deployments if not already present.
9. `kubectl apply` the manifests; verify health and a live Paystack transaction.

### Option C — PaaS
1. Create backend and frontend services on the platform; attach a managed PostgreSQL add-on.
2. Register the `.co.za` domain; configure it on the platform (TLS usually automatic).
3. Set environment variables/secrets in the platform dashboard (JWT, QR, DB, live Paystack keys, CORS origin). Full list: [docs/discovery/environment-variables.md](docs/discovery/environment-variables.md).
4. Build the frontend with the correct `VITE_API_BASE_URL`.
5. Make PostGIS available; Flyway creates the schema on first start (see section 5 for existing databases).
6. Configure SMTP for ticket email.
7. Deploy; verify health and a live Paystack transaction.

## Open Questions to Resolve First

1. Which hosting target (VM, Kubernetes, or PaaS)?
2. Is the `.co.za` domain already registered?
3. Is there a Paystack live (production) account ready?

Answering these determines the exact ordered steps and which configuration changes come next.

## Rate limits and client IPs behind Render

The rate limiters (auth 10/min, discovery 60/min, WebSocket 5 concurrent sessions per IP) key on `request.getRemoteAddr()`. They do not read `X-Forwarded-For` themselves, because any client can set that header and choose its own key.

On Render the app sits behind a proxy, so the raw remote address is the proxy's. The `prod` profile sets `server.forward-headers-strategy=native` (env `SERVER_FORWARD_HEADERS_STRATEGY`). Tomcat's RemoteIpValve then takes the client IP from `X-Forwarded-For`, but only when the connection comes from an internal proxy address (10/8, 172.16/12, 192.168/16, 127/8 and similar).

Trade-offs:
- If the app is reachable directly, without a proxy, from an internal address, that caller could spoof the header. In that case set `SERVER_FORWARD_HEADERS_STRATEGY=none`.
- With `none` behind a proxy, every client shares the proxy's IP and one limit.
- Limits are held in memory per instance. With several instances each one counts separately, so the effective limit multiplies; use a shared store such as Redis if that matters.

## Observability

### Correlation IDs
- Every HTTP response carries `X-Correlation-Id`, including 401, 403, 404 and 429. The frontend sends a fresh UUID per request (`src/services/api.js`); the backend reuses it only if it matches `^[A-Za-z0-9-]{8,64}$`, otherwise it generates a UUID (this blocks log injection). CORS allows and exposes the header.
- The ID is in every log line of the request as `correlationId`. It is not added to the error JSON body (the error contract is fixed at `timestamp,status,error,message,fieldErrors`); read it from the response header.
- Lifecycle events: the outbox row stores the request's ID (`event_outbox.correlation_id`, migration `V5__outbox_correlation_id.sql`; apply it manually where Flyway is off) and `OutboxRelay` sends it as the Kafka record header `correlationId`. `EventLifecycleConsumer` puts it in the MDC while projecting, so projector and realtime broadcast logs share the ID.

### Structured logs
Console logs are JSON in every profile (Spring Boot ECS format, `logging.structured.format.console=ecs`). Useful fields: `@timestamp`, `log.level`, `log.logger`, `message`, `process.thread.name`, `service.name` (`rain-cheque-backend`), `error.type`/`error.message`/`error.stack_trace`, and `correlationId` (from the MDC). Search Render logs for a correlation ID to see one request end to end.

### Health checks
| URL | Access | Use |
|---|---|---|
| `/actuator/health` | public, status only | overall status |
| `/actuator/health/liveness` | public | process is alive (restart if down) |
| `/actuator/health/readiness` | public | ready for traffic: `readinessState`, `db`, and `kafka` when `RAINCHEQUE_KAFKA_ENABLED=true` (broker `describeCluster`, 3 s timeout, `raincheque.kafka.health.timeout-ms`) |

Set Render's **Health Check Path** to `/actuator/health/readiness`. Anonymous callers only see `{"status":"UP"}`; components and details are shown to ADMIN only (`show-details: when_authorized`). The `dev`/`local` profiles still use `show-details: always` for local debugging.

### Metrics
- `/actuator/metrics` and `/actuator/prometheus` require an ADMIN JWT (401 anonymous, 403 for other roles). Every other `/actuator/**` path is ADMIN-only too.
- Scrape: `curl -H "Authorization: Bearer <admin access token>" https://<api-host>/actuator/prometheus`. A Prometheus job needs `authorization: { type: Bearer, credentials: <token> }`; access tokens expire (24 h), so refresh them or scrape from a trusted job that logs in.
- All metrics carry the tag `application="rain-cheque-backend"`. Custom counters: `raincheque_location_projection_total`, `raincheque_realtime_broadcast_total`. Discovery latency comes from Boot's built-in `http_server_requests_seconds{uri="/api/v1/discovery/events/nearby"}` (and `uri="/api/v1/discovery/events"` for viewport search), so no custom timer is added.

### PII and secrets in logs
- Never log passwords, JWTs, refresh tokens, QR secrets, Paystack/Stripe keys, webhook signatures or full request bodies.
- Do not log raw email addresses. Log the user id, or mask with `LogMasking.maskEmail` (`j***@d***.com`). Auth and email-sending logs follow this rule.
- Payment provider references (e.g. Paystack `reference`) are opaque transaction IDs and may be logged to support reconciliation.
- Search keywords are logged by `EventService`; they are user input but not personal data. Revisit if that changes.
