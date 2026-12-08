# Environment variables

This is the single reference for every environment variable the backend and frontend read. It was built from
`backend-spring/rain-cheque-backend/src/main/resources/application*.yml`, the `@Value` / `@ConfigurationProperties`
bindings in `src/main/java`, `frontend/RAIN-CHEQUE/src` (`import.meta.env`), `frontend/RAIN-CHEQUE/Dockerfile`
and `docker/docker-compose.yml`. If you add a variable, add it here.

Templates (placeholders only, never real values):

| File | Scope |
|---|---|
| [`.env.example`](../../.env.example) | Backend run directly (Maven / VS Code), all profiles |
| [`frontend/RAIN-CHEQUE/.env.example`](../../frontend/RAIN-CHEQUE/.env.example) | Vite dev server and builds |
| [`docker/.env.example`](../../docker/.env.example) | `docker/docker-compose.yml` |

## How backend variables map to properties

Variables in the "Explicit" column appear literally as `${VAR}` in the yml. The others work through Spring Boot
relaxed binding: upper-case the property, replace `.` with `_`, drop `-`
(`raincheque.location.max-radius-km` → `RAINCHEQUE_LOCATION_MAXRADIUSKM`). Relaxed-binding variables are optional
tunables; leave them unset unless you need a different value.

Profiles: `dev` (default, H2), `local` (native PostgreSQL + Kafka, also used by Compose), `prod` (Render).
"All" means the variable is read in every profile. Defaults are quoted from the yml or the `@Value` fallback.

## Backend

### Core (5)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `spring.profiles.active` | optional | `dev` | all | no | Selects `dev`, `local` or `prod`. |
| `RAINCHEQUE_EVENTS_TIME_ZONE` (explicit) | `raincheque.events.time-zone` | optional | `Africa/Johannesburg` | all | no | Zone used for event times in lifecycle messages. |
| `RAINCHEQUE_EVENTS_FEWLEFTTHRESHOLDPERCENT` | `raincheque.events.few-left-threshold-percent` | optional | `10` | all | no | "Few left" threshold as % of capacity (0-100). |
| `RAINCHEQUE_EVENTS_FEWLEFTMIN` | `raincheque.events.few-left-min` | optional | `5` | all | no | Minimum ticket count that counts as "few left". |
| `APP_UPLOAD_DIR` | `app.upload.dir` | optional | `./uploads` | all | no | Directory for uploaded event images. |

### Database (6)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `SPRING_DATASOURCE_URL` (explicit) | `spring.datasource.url` | required in prod | none | prod | no | JDBC URL of the managed PostgreSQL. |
| `SPRING_DATASOURCE_USERNAME` (explicit) | `spring.datasource.username` | required in prod | none | prod | no | DB user. |
| `SPRING_DATASOURCE_PASSWORD` (explicit) | `spring.datasource.password` | required in prod | none, required | prod | **yes** | DB password. |
| `DB_URL` (explicit) | `spring.datasource.url` | optional | `jdbc:postgresql://localhost:5432/raincheque` | local | no | JDBC URL for native/Compose PostgreSQL. |
| `DB_USERNAME` (explicit) | `spring.datasource.username` | optional | `raincheque` | local | no | DB user. |
| `DB_PASSWORD` (explicit) | `spring.datasource.password` | required in local | none, required | local | **yes** | DB password. |

`dev` uses an in-memory H2 database configured in `application-dev.yml` and reads no database variables.

### Security: JWT and QR (7)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `SPRING_SECURITY_JWT_SECRET` (explicit) | `spring.security.jwt.secret` | **required** | none, required | all | **yes** | HMAC key that signs access and refresh tokens. At least 256 bits. |
| `SPRING_SECURITY_JWT_EXPIRATION` | `spring.security.jwt.expiration` | optional | `86400000` (24 h, ms) | all | no | Access-token lifetime. |
| `SPRING_SECURITY_JWT_REFRESHEXPIRATION` | `spring.security.jwt.refresh-expiration` | optional | `604800000` (7 days, ms) | all | no | Refresh-token lifetime. |
| `APP_JWT_CLOCK_SKEW_SECONDS` (explicit) | `app.jwt.clock-skew-seconds` | optional | `30` | all | no | Tolerance for `exp`/`iat`/`nbf`. |
| `APP_JWT_ISSUER` (explicit) | `app.jwt.issuer` | optional | `raincheque-api` | all | no | Required `iss` claim. Changing it invalidates all tokens. |
| `APP_JWT_AUDIENCE` (explicit) | `app.jwt.audience` | optional | `raincheque-web` | all | no | Required `aud` claim. Changing it invalidates all tokens. |
| `APP_QR_SECRET` (explicit) | `app.qr.secret` | **required** | none, required | all | **yes** | Key that encrypts/signs ticket QR payloads. |

### CORS (1)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `APP_CORS_ALLOWED_ORIGINS` (explicit) | `app.cors.allowed-origins` | required in prod (must not be empty) | `http://localhost:5173,http://localhost:3000` | all | no | Exact browser origins, comma-separated, no trailing slash, no `*`. Also used for the WebSocket handshake. |

### Payments (15)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `PAYMENT_DEFAULTPROVIDER` | `payment.default-provider` | optional | `PAYSTACK` | all | no | Provider used when a request names none. |
| `PAYSTACK_API_KEY` (explicit) | `payment.providers.PAYSTACK.api-key` | required for payments | empty | all | **yes** | Paystack secret key (`sk_test_...` / `sk_live_...`). Paystack is enabled in every profile. |
| `PAYSTACK_WEBHOOK_SECRET` (explicit) | `payment.providers.PAYSTACK.webhook-secret` | required for webhooks | empty | all | **yes** | Key for HMAC-SHA512 webhook verification. |
| `STRIPE_API_KEY` (explicit) | `payment.providers.STRIPE.api-key` | optional | empty | all (provider disabled) | **yes** | Stripe secret key. Only used if Stripe is enabled. |
| `STRIPE_WEBHOOK_SECRET` (explicit) | `payment.providers.STRIPE.webhook-secret` | optional | empty | all (provider disabled) | **yes** | Stripe webhook signing secret (`whsec_...`). |
| `PAYFAST_API_KEY` (explicit) | `payment.providers.PAYFAST.api-key` | optional | empty | all (provider disabled) | **yes** | PayFast key. |
| `PAYFAST_WEBHOOK_SECRET` (explicit) | `payment.providers.PAYFAST.webhook-secret` | optional | empty | all (provider disabled) | **yes** | PayFast webhook secret. |
| `PAYFAST_MERCHANT_ID` (explicit) | `payment.providers.PAYFAST.properties.merchant-id` | optional | empty | all (provider disabled) | no | PayFast merchant id. |
| `PAYFAST_MERCHANT_KEY` (explicit) | `payment.providers.PAYFAST.properties.merchant-key` | optional | empty | all (provider disabled) | **yes** | PayFast merchant key. |
| `YOCO_SECRET_KEY` (explicit) | `payment.providers.YOCO.api-key` | optional | empty | all (provider disabled) | **yes** | Yoco secret key. |
| `YOCO_WEBHOOK_SECRET` (explicit) | `payment.providers.YOCO.webhook-secret` | optional | empty | all (provider disabled) | **yes** | Yoco webhook secret. |
| `PEACH_API_KEY` (explicit) | `payment.providers.PEACH.api-key` | optional | empty | all (provider disabled) | **yes** | Peach Payments key. |
| `PEACH_WEBHOOK_SECRET` (explicit) | `payment.providers.PEACH.webhook-secret` | optional | empty | all (provider disabled) | **yes** | Peach webhook secret. |
| `OZOW_API_KEY` (explicit) | `payment.providers.OZOW.api-key` | optional | empty | all (provider disabled) | **yes** | Ozow key. |
| `OZOW_WEBHOOK_SECRET` (explicit) | `payment.providers.OZOW.webhook-secret` | optional | empty | all (provider disabled) | **yes** | Ozow webhook secret. |

Only Paystack is enabled (`payment.providers.<NAME>.enabled` in the yml). The `dev` and `local` profiles
override the provider block and only map the Paystack keys, so the other keys are read in `prod` only.
Enabling another provider is a yml change, not an environment variable.

### Mail (4)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `SPRING_MAIL_HOST` | `spring.mail.host` | required in prod for email | `localhost` (dev/local); unset in prod | all | no | SMTP host. |
| `SPRING_MAIL_PORT` | `spring.mail.port` | optional | `25` (dev/local) | all | no | SMTP port. |
| `SPRING_MAIL_USERNAME` | `spring.mail.username` | optional | `noreply@raincheque.com` (sender fallback in `EmailService`) | all | no | SMTP user; also the From address. |
| `SPRING_MAIL_PASSWORD` | `spring.mail.password` | optional | none | all | **yes** | SMTP password. |

### Kafka (7)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `RAINCHEQUE_KAFKA_ENABLED` (explicit) | `raincheque.kafka.enabled` | optional | `false`; `true` in local | all | no | Turns on the outbox relay, topics and Kafka health. |
| `KAFKA_BOOTSTRAP_SERVERS` (explicit) | `spring.kafka.bootstrap-servers` | required when Kafka is on (outside localhost) | `localhost:9092` | all | no | Broker list. Compose uses `kafka:19092`. |
| `RAINCHEQUE_KAFKA_TOPIC_LIFECYCLE` | `raincheque.kafka.topic.lifecycle` | optional | `raincheque.events.lifecycle.v1` | all | no | Lifecycle topic. |
| `RAINCHEQUE_KAFKA_TOPIC_LIFECYCLEDLT` | `raincheque.kafka.topic.lifecycle-dlt` | optional | `raincheque.events.lifecycle.v1.DLT` | all | no | Dead-letter topic. |
| `RAINCHEQUE_KAFKA_OUTBOX_POLLINTERVALMS` | `raincheque.kafka.outbox.poll-interval-ms` | optional | `1000` | all | no | Outbox polling delay. |
| `RAINCHEQUE_KAFKA_OUTBOX_SENDTIMEOUTSECONDS` | `raincheque.kafka.outbox.send-timeout-seconds` | optional | `10` | all | no | Per-message publish timeout. |
| `RAINCHEQUE_KAFKA_HEALTH_TIMEOUTMS` | `raincheque.kafka.health.timeout-ms` | optional | `3000` | all | no | Kafka readiness check timeout. |

### Location (6)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `RAINCHEQUE_LOCATION_ENABLED` (explicit) | `raincheque.location.enabled` | optional | `false`; `true` in local | all | no | Enables the PostGIS projection and the discovery API. Needs PostgreSQL (not H2). |
| `RAINCHEQUE_LOCATION_BACKFILLONSTARTUP` | `raincheque.location.backfill-on-startup` | optional | `true` | all | no | Rebuilds missing projection rows at startup. |
| `RAINCHEQUE_LOCATION_MAXRADIUSKM` | `raincheque.location.max-radius-km` | optional | `50` | all | no | Largest allowed nearby-search radius. |
| `RAINCHEQUE_LOCATION_DEFAULTLIMIT` | `raincheque.location.default-limit` | optional | `100` | all | no | Results returned when no limit is given. |
| `RAINCHEQUE_LOCATION_MAXLIMIT` | `raincheque.location.max-limit` | optional | `200` | all | no | Largest allowed limit. |
| `RAINCHEQUE_LOCATION_MAXBOUNDSSPANDEGREES` | `raincheque.location.max-bounds-span-degrees` | optional | `5.0` | all | no | Largest bounds query per axis. Keep in sync with `VITE_MAP_MAX_BOUNDS_SPAN`. |

### Discovery and rate limits (3)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `RAINCHEQUE_RATELIMIT_DISCOVERY_ENABLED` (explicit) | `raincheque.ratelimit.discovery.enabled` | optional | `true` | all | no | Per-IP limit on discovery endpoints. |
| `RAINCHEQUE_RATELIMIT_DISCOVERY_RPM` (explicit) | `raincheque.ratelimit.discovery.requests-per-minute` | optional | `60` | all | no | Requests per minute per client IP. |
| `RAINCHEQUE_RATELIMIT_WS_MAX_CONNECTIONS_PER_IP` (explicit) | `raincheque.ratelimit.websocket.max-connections-per-ip` | optional | `5` | all | no | Concurrent WebSocket sessions per IP. |

Limits are in memory and per instance, keyed on the client IP (see `SERVER_FORWARD_HEADERS_STRATEGY`).

### Realtime (6)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `RAINCHEQUE_REALTIME_ENABLED` (explicit) | `raincheque.realtime.enabled` | optional | `false`; `true` in local | all | no | Enables the STOMP endpoint and live discovery updates. |
| `RAINCHEQUE_REALTIME_SOCKJS_ENABLED` (explicit) | `raincheque.realtime.sockjs-enabled` | optional | `false` | all | no | Adds a SockJS fallback at `<endpoint>-sockjs`. The frontend does not use it. |
| `RAINCHEQUE_REALTIME_ENDPOINT` | `raincheque.realtime.endpoint` | optional | `/ws` | all | no | Handshake path. The frontend assumes `/ws`. |
| `RAINCHEQUE_REALTIME_TOPIC` | `raincheque.realtime.topic` | optional | `/topic/discovery/events` | all | no | Broadcast topic. The frontend assumes the default. |
| `RAINCHEQUE_REALTIME_ALLOWEDORIGINS` | `raincheque.realtime.allowed-origins` | optional | `${app.cors.allowed-origins}` | all | no | Handshake origins. Leave unset so it follows `APP_CORS_ALLOWED_ORIGINS`. |
| `RAINCHEQUE_REALTIME_HEARTBEATMS` | `raincheque.realtime.heartbeat-ms` | optional | `10000` | all | no | STOMP heartbeat interval. |

### Observability / actuator (2)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE` | `management.endpoints.web.exposure.include` | optional | `health,info,metrics,prometheus` | all | no | Exposed actuator endpoints. Everything except `/actuator/health/**` needs ADMIN. |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | `logging.structured.format.console` | optional | `ecs` | all | no | Console log format (ECS JSON). |

The yml has no explicit placeholders here; these are the two settings worth overriding.

### Springdoc (2)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `SPRINGDOC_APIDOCS_ENABLED` | `springdoc.api-docs.enabled` | optional | enabled; `false` in prod | all | no | `/v3/api-docs`. |
| `SPRINGDOC_SWAGGERUI_ENABLED` | `springdoc.swagger-ui.enabled` | optional | enabled; `false` in prod | all | no | `/swagger-ui.html`. |

### Server / proxy (2)

| Variable | Property | Req. | Default | Profiles | Secret | Description |
|---|---|---|---|---|---|---|
| `SERVER_FORWARD_HEADERS_STRATEGY` (explicit) | `server.forward-headers-strategy` | optional | `native` | prod | no | `native` trusts `X-Forwarded-For` from internal proxy addresses (Render). Set `none` when no proxy is in front. |
| `SERVER_PORT` | `server.port` | optional | `8081` | all | no | HTTP port. |

Backend total: 66 variables, 36 of them explicit placeholders.

## Frontend (12)

Vite inlines every `VITE_*` value into the JavaScript bundle **at build time**. All of them are public: anyone can
read them in the browser. Changing one requires a rebuild.

| Variable | Default | Docker build arg | Description |
|---|---|---|---|
| `VITE_API_BASE_URL` | `http://localhost:8081/api/v1` | yes, **set on Render** | REST base URL. |
| `VITE_GOOGLE_MAPS_API_KEY` | empty (map shows "Maps key not configured") | yes, **set on Render** | Browser key restricted by HTTP referrer. See [google-maps-key.md](google-maps-key.md). |
| `VITE_GOOGLE_MAPS_MAP_ID` | empty → `DEMO_MAP_ID` | yes, **set on Render** | Map ID for Advanced Markers. Use a real one in production. |
| `VITE_MAP_DEFAULT_LAT` | `-26.2041` | yes | Initial centre latitude. |
| `VITE_MAP_DEFAULT_LNG` | `28.0473` | yes | Initial centre longitude. |
| `VITE_MAP_DEFAULT_ZOOM` | `11` (clamped 1-20) | yes | Initial zoom. |
| `VITE_PLACES_ENABLED` | `false` | yes | Location search box (Places API (New)). |
| `VITE_REALTIME_ENABLED` | `false` | yes, set on Render if realtime is on | Live marker updates. Needs `RAINCHEQUE_REALTIME_ENABLED=true`. |
| `VITE_REALTIME_URL` | derived from `VITE_API_BASE_URL` (`.../api/v1` → `ws(s)://.../ws`) | yes | Explicit socket URL. |
| `VITE_MAP_MAX_BOUNDS_SPAN` | `5` | **no** | Largest bounds request per axis. Must match `RAINCHEQUE_LOCATION_MAXBOUNDSSPANDEGREES`. |
| `VITE_MAP_BOUNDS_DEBOUNCE_MS` | `400` (clamped 0-2000) | **no** | Delay after map movement before refetching. |
| `VITE_ENABLE_MOCKS` | off (only exactly `true` enables) | **no** | MSW mocks in the dev server. Ignored in production builds. |

"Docker build arg" means `frontend/RAIN-CHEQUE/Dockerfile` declares an `ARG` for it. On Render, set those as
environment variables on the frontend service; Render passes them to the Docker build. The three variables marked
**no** are not declared, so Docker and Render builds always use their defaults.

## Docker Compose

`docker/docker-compose.yml` refuses to start unless these are set in `docker/.env`:
`POSTGRES_PASSWORD`, `SPRING_SECURITY_JWT_SECRET`, `APP_QR_SECRET`, `PAYSTACK_API_KEY`, `PAYSTACK_WEBHOOK_SECRET`,
`PGADMIN_DEFAULT_PASSWORD`.

Optional, with Compose defaults: `POSTGRES_USER` (`raincheque_admin`), `APP_JWT_ISSUER`, `APP_JWT_AUDIENCE`,
`RAINCHEQUE_KAFKA_ENABLED`, `RAINCHEQUE_LOCATION_ENABLED`, `RAINCHEQUE_REALTIME_ENABLED` (all `true`),
`APP_CORS_ALLOWED_ORIGINS` (`http://localhost:3000`), and the nine frontend build args.

Compose-only variables: `POSTGRES_USER` and `POSTGRES_PASSWORD` configure the Postgres container and are passed to the
backend as `DB_USERNAME` / `DB_PASSWORD`. `PGADMIN_DEFAULT_PASSWORD` configures pgAdmin. Compose sets
`SPRING_PROFILES_ACTIVE=local`, `DB_URL` and `KAFKA_BOOTSTRAP_SERVERS` itself.

## Secrets policy

- Secrets live only in a git-ignored `.env` (root, `docker/`, `frontend/RAIN-CHEQUE/` all ignore `.env`) or in the
  Render service's Environment settings. The `.env.example` files hold placeholders only.
- Never put a secret in a `VITE_*` variable. Vite publishes it in the bundle. The Google Maps key is the one
  intentional exception: it is a public browser key and is protected by referrer and API restrictions.
- Secrets are: `SPRING_SECURITY_JWT_SECRET`, `APP_QR_SECRET`, `SPRING_DATASOURCE_PASSWORD`, `DB_PASSWORD`,
  `POSTGRES_PASSWORD`, `PGADMIN_DEFAULT_PASSWORD`, `SPRING_MAIL_PASSWORD`, and every payment key and webhook secret.
- Use different values per environment. Use Paystack test keys (`sk_test_...`) outside production.

Generate strong values (48 random bytes, base64):

```sh
openssl rand -base64 48
```

Windows PowerShell:

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

### Rotation

- Rotating `SPRING_SECURITY_JWT_SECRET` invalidates every access and refresh token, so all users are logged out.
  Rotate during a quiet period and expect a wave of logins.
- Rotating `APP_QR_SECRET` makes QR codes on already-issued tickets fail verification. Do it only after a compromise,
  and plan to reissue tickets for upcoming events.
- Changing `APP_JWT_ISSUER` or `APP_JWT_AUDIENCE` also invalidates all tokens.
- One-time re-login: the release that started enforcing `iss`/`aud` and `token_type` claims rejects tokens issued
  before it, so every user had to log in once after that deploy. No action is needed beyond that.

## Known issues (not fixed here)

- No secret-like defaults exist in `src/main/resources`: every secret placeholder has no default or an empty one.
- `src/test/resources/application.yml` and `application-test.yml` contain hard-coded test values for the JWT secret,
  QR secret and Paystack/Stripe keys. They are clearly fake (`test-...`, `sk_test_fake_...`) and test-only.
- `app.ticket.batch-size`, `app.ticket.storage-path` and `app.ticket.email-attachment-enabled` are set in
  `application.yml` but no Java code reads them, so they are not listed as variables.
- `management.health.redis.enabled` appears in `application-dev.yml` / `application-local.yml`, but the app has no
  Redis code: `spring-boot-starter-data-redis` is on the classpath (pom.xml) but nothing uses it, rate limiting
  is in memory, and no `REDIS_*` variable is read.
