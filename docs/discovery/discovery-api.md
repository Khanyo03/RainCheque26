# Discovery API

Public, read-only endpoints for the map-based event discovery feature. They need no authentication and
accept only `GET`.

The endpoints exist only when `raincheque.location.enabled=true` (env `RAINCHEQUE_LOCATION_ENABLED`).
With location disabled they are absent from the app and from the OpenAPI docs.

**Live docs (dev/local only):** `http://localhost:8081/swagger-ui.html`, with the raw spec at
`/v3/api-docs`. Both are disabled in the `prod` profile.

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
| `north`, `south` | degrees latitude | Required, -90 to 90 |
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
{ "status": 404, "error": "Not Found", "message": "Event not found" }
```

The exact `fieldErrors` messages come from the validator; the examples above show the shape.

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
| `/v3/api-docs`, swagger | GET | dev only (disabled in `prod`) |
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

**API docs.** `/swagger-ui.html` and `/v3/api-docs` are disabled in the `prod` profile.

**Phase 6.** Rate limiting, maximum spatial bounds and correlation IDs are covered in Phase 6, not here.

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

Spatial caps, enforced by `LocationQueryValidator` on both search endpoints: bounds span at most 5° per axis, radius at most 50 km, `limit` clamped to 200, `category` at most 100 characters. `GET /events/{id}` takes no spatial input.
