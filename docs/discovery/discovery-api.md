# Discovery API

Public, read-only endpoints for the map-based event discovery feature. They need no authentication and
accept only `GET`. Any other method on `/api/v1/discovery/**` without a valid JWT gets **401**.

The endpoints exist only when `raincheque.location.enabled=true` (env `RAINCHEQUE_LOCATION_ENABLED`).
With location disabled they are absent from the app and from the OpenAPI docs.

Only `PUBLISHED` events are returned. Data comes from the `event_location` projection, and rows with any
other status (`DRAFT`, `CANCELLED`, `COMPLETED`) are excluded from every endpoint, including
`/events/{eventId}`. Architecture overview: [README.md](README.md).

## OpenAPI (live spec)

| Path | Content |
|---|---|
| `/v3/api-docs` | OpenAPI 3 JSON (`springdoc.api-docs.path`) |
| `/swagger-ui.html` | Swagger UI (`springdoc.swagger-ui.path`) |

- Available in the `dev` and `local` profiles, at `http://localhost:8081`. The discovery operations appear
  only when location is enabled, so use the `local` profile (or set `RAINCHEQUE_LOCATION_ENABLED=true`).
  In plain `dev` the spec has no discovery tag.
- Disabled in `prod` (`springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`), so no spec
  or UI is served there.
- Security: `SecurityConfig` permits `GET /v3/api-docs/**`, `/swagger-ui/**` and `/swagger-ui.html`
  without a JWT, in every profile. Other methods on those paths need a JWT. The prod protection comes from
  springdoc being disabled, not from Spring Security.
- The discovery operations are documented with `security = {}` (public) and carry the 400/404 examples
  shown below.

## Endpoints

| Method and path | Purpose |
|---|---|
| `GET /api/v1/discovery/events` | Published events inside a map viewport (bounding box) |
| `GET /api/v1/discovery/events/nearby` | Published events within a radius of a point, with distance |
| `GET /api/v1/discovery/events/{eventId}` | One published event |

## Parameters

### Viewport search (`/events`)

| Param | Unit / format | Rules |
|---|---|---|
| `north`, `south` | degrees latitude | Required, -90 to 90, `south` ≤ `north` |
| `east`, `west` | degrees longitude | Required, -180 to 180. `west > east` means the box crosses the antimeridian |
| | | The box spans at most 5° in each direction |

### Nearby search (`/events/nearby`)

| Param | Unit / format | Rules |
|---|---|---|
| `latitude` | degrees | Required, -90 to 90 |
| `longitude` | degrees | Required, -180 to 180 |
| `radiusMeters` | metres | Required, > 0 and ≤ 50000 |

### Shared filters (both searches)

| Param | Format | Rules |
|---|---|---|
| `from`, `to` | ISO-8601 date-time **with an offset** (`Z` or `+02:00`), read as UTC | Optional. An event matches when it overlaps `[from, to]`: its end (or start, when it has no end) is ≥ `from` and its start is ≤ `to`. Both ends inclusive. `from` must not be after `to`. A value without an offset is a 400 |
| `category` | string | Optional. Exact, case-sensitive match; values from `GET /api/v1/events/categories`. Blank means no filter. Max 100 characters |
| `limit` | integer | Default 100, minimum 1. Values above 200 are clamped to 200 |

All filters combine with AND. Every missing or invalid parameter is reported together in one 400.

## Response example

`GET /api/v1/discovery/events/nearby?latitude=-26.2041&longitude=28.0473&radiusMeters=5000`

```json
{
  "items": [
    {
      "id": 7,
      "version": 3,
      "title": "Jazz Night",
      "category": "MUSIC",
      "venueName": "Blue Hall",
      "startTime": "2026-12-20T18:00:00Z",
      "endTime": "2026-12-20T21:00:00Z",
      "latitude": -26.2041,
      "longitude": 28.0473,
      "distanceMeters": 412.5,
      "minPrice": 150.00,
      "detailsPath": "/events/7"
    }
  ],
  "count": 1,
  "limit": 100,
  "truncated": false
}
```

- Times are UTC.
- `distanceMeters` is set only by the nearby search; it is null for the viewport search and the single-event endpoint.
- `minPrice` is the lowest active ticket-tier price, or null when there is no active tier. There is no currency field.
- `detailsPath` is the frontend route of the event details page.
- `limit` is the effective (clamped) limit. `truncated` is true when `count == limit`, meaning there may be more results.

`GET /api/v1/discovery/events/{eventId}` returns a single item object in the same shape.

## Errors

All errors use the standard `ErrorResponse` shape.

Validation failure (400):

```json
{
  "timestamp": "2026-12-01T10:15:30Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Invalid location query",
  "fieldErrors": [
    { "field": "radiusMeters", "message": "must be greater than 0 and at most 50000 metres" }
  ]
}
```

Type mismatch (400), for example `from` without an offset or a non-numeric event ID:

```json
{
  "timestamp": "2026-12-01T10:15:30Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Invalid request parameter",
  "fieldErrors": [
    { "field": "from", "message": "must be an ISO-8601 date-time with a UTC offset, e.g. 2026-12-20T00:00:00Z or 2026-12-20T00:00:00+02:00" }
  ]
}
```

Not found (404) from `/events/{eventId}`. Unknown, draft, cancelled and non-positive IDs all return the
same response, so it never reveals that an unpublished event exists:

```json
{ "timestamp": "2026-12-01T10:15:30Z", "status": 404, "error": "Not Found",
  "message": "Event not found", "fieldErrors": null }
```

Unauthenticated non-GET request (401), written by `RestAuthErrorHandlers`. An authenticated user without
the required role gets the same shape with 403 and `"Access denied"`; no discovery path needs a role.

```json
{ "timestamp": "2026-12-01T10:15:30Z", "status": 401, "error": "Unauthorized",
  "message": "Authentication failed", "fieldErrors": null }
```

Every error body has exactly the keys `timestamp`, `status`, `error`, `message`, `fieldErrors`
(pinned in `DiscoveryApiContractTest`); `fieldErrors` is `null` when there are none. The exact
`fieldErrors` messages come from the validator; the examples above show the shape. 429 is described under
[Rate limits](#rate-limits).

## Correlation ID

Every response carries `X-Correlation-Id` (set by `CorrelationIdFilter`, which runs before security and
rate limiting, so 401 and 429 responses have it too). A client may send its own value; it is reused only if
it matches `^[A-Za-z0-9-]{8,64}$`, otherwise a random UUID is used. The header is allowed and exposed by
CORS. The same ID is logged as MDC `correlationId` and travels to Kafka (see
[kafka-contract.md](kafka-contract.md#correlation-id)).

## Routing (no API Gateway)

**Decision.** The project is a modular monolith (Option B) hosted on Render. There is no API Gateway and
none was added. The discovery endpoints are part of the Spring Boot backend, and the React frontend calls
that backend directly.

**Route table**

| Route | Method | Auth |
|---|---|---|
| `/api/v1/discovery/**` | GET | public (other methods need a JWT) |
| `/ws` (`raincheque.realtime.endpoint`) | GET upgrade | public (other methods need a JWT) |
| `/ws-sockjs` | all (SockJS uses POST xhr transports) | optional, off by default (`raincheque.realtime.sockjs-enabled`) |
| `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html` | GET | public; served in dev/local only (springdoc disabled in `prod`) |
| everything else | | unchanged |

The WebSocket permits are derived from `raincheque.realtime.endpoint` rather than hard-coded, so changing
the endpoint moves the permit with it and the old `/ws` path is no longer public. The endpoint is
validated at startup (leading `/`, literal segments only, not under `/api`). See `realtime-contract.md`.

**What routes the discovery endpoints**

- `SecurityConfig` permits `GET /api/v1/discovery/**` without authentication.
- CORS is applied to `/**` from `app.cors.allowed-origins`.
- The frontend base URL comes from `VITE_API_BASE_URL` (`src/services/api.js`).

**Request path in dev.** The browser loads the app from Vite at `http://localhost:5173`. `vite.config.js`
has no proxy. Axios calls `http://localhost:8081/api/v1/discovery/events` directly (the fallback value,
also set in `frontend/RAIN-CHEQUE/.env`). The request is cross-origin, so the browser sends it under CORS.
The default `app.cors.allowed-origins` is `http://localhost:5173,http://localhost:3000`.

**Request path in production.** The frontend image is static files served by nginx. `nginx.conf` only
serves the SPA (`try_files ... /index.html`) and `/healthz`. It does not proxy `/api`. `VITE_API_BASE_URL`
is baked in at build time, so the browser calls the backend URL directly, for example
`https://<backend-host>/api/v1/discovery/events`. No nginx change is needed for discovery. The frontend
image must be built with `VITE_API_BASE_URL` pointing at the deployed backend (see `DEPLOYMENT.md`).

**CORS.** Add the deployed frontend origin to `app.cors.allowed-origins`. Set the environment variable
`APP_CORS_ALLOWED_ORIGINS` on the backend service to a comma-separated list, for example
`https://app.example.co.za`. Without it the browser blocks the calls.

**API docs.** See [OpenAPI](#openapi-live-spec).

**If a gateway or reverse proxy is added later.** Proxy `/api` and the WebSocket path (`/ws`) to the
backend. The WebSocket location must pass the `Upgrade` and `Connection` headers and use an idle timeout of
at least 60 s, well above the 10 s STOMP heartbeat, or the proxy will drop idle sockets. The proxy origin
then replaces the backend origin in `VITE_API_BASE_URL`, and CORS moves to the proxy or stays on the
backend. Example nginx snippet (documentation only; the shipped `nginx.conf` is unchanged):

```nginx
location /api/ {
    proxy_pass http://backend:8081;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}

location = /ws {
    proxy_pass http://backend:8081;
    proxy_http_version 1.1;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header Host $host;
    proxy_read_timeout 75s;
    proxy_send_timeout 75s;
}
```

## Rate limits

All `/api/v1/discovery/**` endpoints share one per-client-IP limit: **60 requests per minute** (fixed one-minute window, in memory, per backend instance).

| Property | Default | Meaning |
|---|---|---|
| `raincheque.ratelimit.discovery.enabled` (`RAINCHEQUE_RATELIMIT_DISCOVERY_ENABLED`) | `true` | Switch for the discovery limit |
| `raincheque.ratelimit.discovery.requests-per-minute` (`RAINCHEQUE_RATELIMIT_DISCOVERY_RPM`) | `60` | Requests allowed per IP per window |

Every discovery response carries `X-RateLimit-Limit` and `X-RateLimit-Remaining`. Over the limit the server returns **429** with `Retry-After` (seconds until the window resets) and the standard error body:

```json
{"timestamp":"2026-12-01T10:15:30Z","status":429,"error":"Too Many Requests",
 "message":"Too many requests. Please try again shortly.","fieldErrors":null}
```

The client IP is the servlet remote address. In production `server.forward-headers-strategy=native` makes that the real client IP behind Render's proxy (see DEPLOYMENT.md). The `/api/v1/auth/**` limit (10 per minute) is separate and unchanged.

With the limit disabled, the `X-RateLimit-*` headers are not sent. Tracking is capped at 10,000 IPs per limiter; when full, new IPs pass unlimited until windows expire.

Spatial caps, enforced by `LocationQueryValidator` on both search endpoints. The numeric ones come from `LocationProperties` (`raincheque.location.*`, validated at startup, no env variables):

| Property | Default | Rule |
|---|---|---|
| `max-bounds-span-degrees` | `5.0` | Max latitude span and max (antimeridian-aware) longitude span |
| `max-radius-km` | `50` | `radiusMeters` must be ≤ this × 1000 |
| `default-limit` | `100` | Used when `limit` is absent (must be ≤ `max-limit`) |
| `max-limit` | `200` | Larger `limit` values are clamped |

`category` is capped at 100 characters (fixed). `GET /events/{id}` takes no spatial input.
