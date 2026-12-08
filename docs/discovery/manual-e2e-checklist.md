# Manual end-to-end checklist: map-based event discovery

A printable checklist for the native-Windows `local` setup ([startup.md](startup.md), route A). Each step gives the action, the exact URL or command, and the expected result. Tick each box when the result matches.

Addresses used throughout:

| Part | Address |
|---|---|
| Frontend (Vite) | http://localhost:5173 |
| Backend | http://localhost:8081 |
| Discovery API | http://localhost:8081/api/v1/discovery/events |
| WebSocket (STOMP) | ws://localhost:8081/ws, topic `/topic/discovery/events` |

Commands are for `cmd` unless marked PowerShell. Use `curl.exe` (Windows 10 ships it), not the PowerShell `curl` alias.

---

## 1. Preconditions

### 1.1 Services running
- [ ] PostgreSQL service started: `net start postgresql-x64-17`. Expected: "started" or "already been started".
- [ ] Kafka started (startup.md step 2). Expected: `Kafka Server started` in its window.
- [ ] Backend started with `SPRING_PROFILES_ACTIVE=local` (startup.md step 3). The `local` profile turns on `RAINCHEQUE_KAFKA_ENABLED`, `RAINCHEQUE_LOCATION_ENABLED` and `RAINCHEQUE_REALTIME_ENABLED`. If you override any of them, all three must be `true`. Expected: `Started ...Application` in the log.
- [ ] Frontend `.env` has `VITE_REALTIME_ENABLED=true` and `VITE_API_BASE_URL=http://localhost:8081/api/v1`; `npm run dev` running. Expected: Vite prints `http://localhost:5173/`.

### 1.2 Google Maps key
- [ ] `VITE_GOOGLE_MAPS_API_KEY` is set to a browser key restricted to `http://localhost:5173/*` ([google-maps-key.md](google-maps-key.md)).
- If you have **no key**: http://localhost:5173/discover shows "Map unavailable: Google Maps key not configured". You can still run every curl/REST step (sections 2.5, 2.11, 2.12 partly, 3, 4.1 REST part) and the WebSocket steps that only check the badge. Skip the marker/card steps (AC 1, 3, 4, 5 UI, 6 UI, 7-10 marker parts) and mark them "not tested" in the sign-off.

### 1.3 Seed accounts
The local seed (`db/seed/postgresql/V2__seed_reference_data.sql`) creates:

| Email | Role |
|---|---|
| `admin@raincheque.com` | ADMIN |
| `venue@example.com` | VENUE_ADMIN |
| `user@example.com` | USER |

Passwords: see the seed data or use your own. Note: the stored hash for `user@example.com` has an extra trailing `.`, so that account may not log in. If it fails, register a fresh USER account at http://localhost:5173/register and use that wherever "user" appears below.

- [ ] Log in as admin at http://localhost:5173/login. Expected: redirected, navbar shows the admin entry for Event Management.

### 1.4 Health
- [ ] `curl.exe -s http://localhost:8081/actuator/health/readiness` Expected: `"status":"UP"` (group includes `db` and `kafka`).
- [ ] `psql -U raincheque -d raincheque -c "SELECT count(*) FROM event_location;"` Expected: greater than 0 (backfill ran).

### 1.5 Test data notes
- Seeded venues are in the USA: 1 Grand Theater (New York 40.7590, -73.9845), 2 City Arena (Los Angeles 34.0430, -118.2673), 3 Jazz Club (Chicago 41.8781, -87.6298). Seeded events 1-3 are PUBLISHED, categories MUSIC/THEATRE/MUSIC.
- The map opens on Johannesburg (-26.2041, 28.0473, zoom 11), so the seeded markers are **not** in the initial view. Type a US city in the search box (if Places is enabled) or pan/zoom to the USA.
- Seed start times are relative to when V2 ran (now + 7/15/30 days). On an old database they may be in the past; use date filters accordingly.

### 1.6 Create a test event at a known location (Johannesburg CBD)
The admin event form (`/admin/events/new`) only takes a numeric **Venue ID**. There is no venue API or venue UI in the backend, so coordinates cannot be set through the UI. Create the venue and set its coordinates with SQL (known gap, see section 5):

```
psql -U raincheque -d raincheque
INSERT INTO venues (name, address, city, country, capacity, latitude, longitude)
  VALUES ('Test Venue JHB', '1 Commissioner St', 'Johannesburg', 'South Africa', 500, -26.2041, 28.0473)
  RETURNING id;
```

To move an existing venue instead: `UPDATE venues SET latitude=-26.2041, longitude=28.0473 WHERE id=<venue id>;`

Venue changes made in SQL do not emit a lifecycle message. They reach the map only when an event at that venue is next saved or its status changes.

- [ ] Note the returned venue id: ______
- [ ] As admin, open http://localhost:5173/admin/events/new. Fill title "E2E Jazz JHB", category `MUSIC`, the venue id above, a start time tomorrow, an end time 3 hours later, and at least one ticket tier with a price. Save. Expected: the event appears in http://localhost:5173/admin/events with status DRAFT. Note its id: ______

---

## 2. Acceptance criteria

### 2.1 AC 1: discovery page shows published events
- [ ] Open http://localhost:5173/discover. Expected: a loading state, then the map centred on Johannesburg.
- [ ] Pan/zoom to the USA (or search "New York"). Expected: markers at New York, Los Angeles and Chicago (seed events 1-3).
- [ ] Zoom out to the whole USA. Expected: markers cluster when close together (FR-2).
- [ ] Pan to an empty area (e.g. the ocean). Expected: an empty-state message, no error.

### 2.2 AC 2: cancelled and unpublished events are hidden
- [ ] With the test event still DRAFT, view Johannesburg CBD on `/discover`. Expected: no marker for "E2E Jazz JHB".
- [ ] `curl.exe -s "http://localhost:8081/api/v1/discovery/events/<test id>"` Expected: 404 `"Event not found"`.
- [ ] (Re-checked after cancel in 2.9.)

### 2.3 AC 3: marker shows correct public information
- [ ] Click the New York marker. Expected: card with title "Summer Music Festival", venue "Grand Theater", start date/time in your local time, category MUSIC, and the lowest active price (79.99).
- [ ] Press Escape. Expected: the card closes.

### 2.4 AC 4: card opens the event details page
- [ ] Open the card again and follow its link. Expected: http://localhost:5173/events/1 opens the existing details page for the same event.

### 2.5 AC 5: location search and map movement
- [ ] UI: pan the map and stop. Expected: one new request about 400 ms after you stop (DevTools, Network, filter `discovery`), not one per pan frame. Markers match the new area.
- [ ] UI (Places enabled only, `VITE_PLACES_ENABLED=true`): type "Chicago" and pick the suggestion. Expected: map moves to Chicago, Jazz Club marker appears.
- [ ] REST nearby: `curl.exe -s "http://localhost:8081/api/v1/discovery/events/nearby?latitude=41.8781&longitude=-87.6298&radiusMeters=5000"` Expected: 200, `items` contains "Jazz Night" with a `distanceMeters` value.
- [ ] REST viewport: `curl.exe -s "http://localhost:8081/api/v1/discovery/events?north=42&south=41&east=-87&west=-88"` Expected: 200, only Jazz Night.

### 2.6 AC 6: category and date filters
- [ ] On `/discover` over the USA, choose category THEATRE. Expected: only the Los Angeles marker remains.
- [ ] Clear category; set a date range covering only the next 10 days. Expected: only Jazz Night (now + 7 days) remains, if the seed dates are current.
- [ ] Set category MUSIC and the same date range together. Expected: only Jazz Night.
- [ ] Click the clear-filters action. Expected: all three markers return.
- [ ] REST: `curl.exe -s "http://localhost:8081/api/v1/discovery/events?north=50&south=30&east=-70&west=-75&category=MUSIC"` Expected: only Summer Music Festival (New York box).

### 2.7 AC 7: newly published event appears live
- [ ] Tab A: `/discover` over Johannesburg CBD. Expected: green "Live" badge in the sidebar.
- [ ] Tab B: http://localhost:5173/admin/events, change "E2E Jazz JHB" status to PUBLISHED.
- [ ] Back in tab A without refreshing. Expected: the marker appears within a few seconds.

### 2.8 AC 8: updated event reflects new data
- [ ] Tab B: edit the test event (http://localhost:5173/admin/events/<id>/edit), change the title to "E2E Jazz JHB v2", save.
- [ ] Tab A: click the marker. Expected: the card shows the new title without a refresh.

### 2.9 AC 9: cancelled event is removed
- [ ] Tab B: change the test event status to CANCELLED.
- [ ] Tab A. Expected: the marker disappears without a refresh.
- [ ] `curl.exe -s "http://localhost:8081/api/v1/discovery/events/<test id>"` Expected: 404.
- [ ] Set it back to PUBLISHED for later steps. Expected: marker returns.

### 2.10 AC 10: reconnect refetches the snapshot
- [ ] Tab A on Johannesburg CBD showing "Live".
- [ ] Stop the backend (`Ctrl+C` in its window). Expected: the badge changes to "Live updates paused"; existing markers stay.
- [ ] While it is down, change the test event in SQL so a refetch shows a difference: `psql -U raincheque -d raincheque -c "UPDATE event_location SET title='Changed while offline' WHERE event_id=<test id>;"` (projection row; this simulates a missed message).
- [ ] Start the backend again (`mvn spring-boot:run`). Expected: badge returns to "Live" with "Reconnected. Map refreshed."; clicking the marker shows "Changed while offline", proving the page refetched rather than waiting for a socket message.
- [ ] Restore the title by saving the event once in the admin UI.

### 2.11 AC 11: invalid input returns a documented 400
Each command should return HTTP 400 with `"fieldErrors"` naming the field. `-i` shows the status line.

- [ ] Bad latitude: `curl.exe -i "http://localhost:8081/api/v1/discovery/events/nearby?latitude=95&longitude=28.0473&radiusMeters=1000"` Expected: 400, field `latitude`.
- [ ] Radius over 50000: `curl.exe -i "http://localhost:8081/api/v1/discovery/events/nearby?latitude=-26.2041&longitude=28.0473&radiusMeters=50001"` Expected: 400, field `radiusMeters`.
- [ ] Negative radius: same with `radiusMeters=-1`. Expected: 400, field `radiusMeters`.
- [ ] Span over 5°: `curl.exe -i "http://localhost:8081/api/v1/discovery/events?north=0&south=-10&east=30&west=25"` Expected: 400 (latitude span 10°).
- [ ] Date without offset: `curl.exe -i "http://localhost:8081/api/v1/discovery/events?north=-26&south=-27&east=29&west=28&from=2026-12-20T00:00:00"` Expected: 400 `"Invalid request parameter"`, field `from`.
- [ ] Missing parameter: `curl.exe -i "http://localhost:8081/api/v1/discovery/events?north=-26"` Expected: 400 listing the missing bounds together.

### 2.12 AC 12: existing flows still work
- [ ] Login: http://localhost:5173/login as admin. Expected: success.
- [ ] Event creation: done in 1.6. Expected: it worked.
- [ ] Event list and details: http://localhost:5173/events and http://localhost:5173/events/1. Expected: page loads with tiers and availability badges.
- [ ] Booking (Paystack test mode, only if `PAYSTACK_API_KEY` is an `sk_test_` key): as a USER, on http://localhost:5173/events/1 pick a tier and check out. Expected: redirect to the Paystack test page; pay with Paystack's test card; return verifies the payment (`POST /api/v1/payments/verify`).
- [ ] Tickets: http://localhost:5173/tickets. Expected: the new ticket(s) listed (admin also sees the two seeded Jazz Night tickets).
- [ ] If Paystack is not configured: mark booking "not tested".

### 2.13 AC 13: no TypeScript files
- [ ] `cd C:\RainCheque\RainCheque26\frontend\RAIN-CHEQUE` then `dir /s /b src\*.ts src\*.tsx` Expected: `File Not Found`.

---

## 3. Security spot checks

Get an admin JWT first (replace the password):

```
curl.exe -s -X POST http://localhost:8081/api/v1/auth/login -H "Content-Type: application/json" -d "{\"email\":\"admin@raincheque.com\",\"password\":\"<password>\"}"
```

Copy the `token` value from the response; below it is `<ADMIN_JWT>`. Do the same with the USER account for `<USER_JWT>`.

- [ ] 401 without a token: `curl.exe -i http://localhost:8081/api/v1/admin/events` Expected: 401 `"Authentication failed"`.
- [ ] 401 for a non-GET on discovery: `curl.exe -i -X POST http://localhost:8081/api/v1/discovery/events` Expected: 401.
- [ ] 403 wrong role: `curl.exe -i http://localhost:8081/api/v1/admin/events -H "Authorization: Bearer <USER_JWT>"` Expected: 403 `"Access denied"`.
- [ ] 429 rate limit (PowerShell, within one minute):
  ```powershell
  1..61 | ForEach-Object {
    try { (Invoke-WebRequest -UseBasicParsing "http://localhost:8081/api/v1/discovery/events?north=-26&south=-27&east=29&west=28").StatusCode }
    catch { [int]$_.Exception.Response.StatusCode }
  }
  ```
  Expected: 60 × `200`, then `429`. Wait a minute before continuing, or the map will also get 429s.
- [ ] 6th WebSocket connection refused (optional): open `/discover` in 6 tabs of the same browser. Expected: tabs 1-5 show "Live", the 6th shows "Live updates paused" (limit 5 per IP, `RAINCHEQUE_RATELIMIT_WS_MAX_CONNECTIONS_PER_IP`). Close a tab and the 6th reconnects on its next retry. Skip if impractical.
- [ ] Disallowed CORS origin: `curl.exe -i "http://localhost:8081/api/v1/discovery/events?north=-26&south=-27&east=29&west=28" -H "Origin: http://evil.example"` Expected: 403 `Invalid CORS request`, no `Access-Control-Allow-Origin`. With `-H "Origin: http://localhost:5173"`: 200 and `Access-Control-Allow-Origin: http://localhost:5173`.
- [ ] Correlation ID echoed: `curl.exe -i "http://localhost:8081/api/v1/discovery/events?north=-26&south=-27&east=29&west=28" -H "X-Correlation-Id: manual-test-0001"` Expected: response header `X-Correlation-Id: manual-test-0001`. With `-H "X-Correlation-Id: bad!"` a random UUID comes back instead.
- [ ] Prometheus anonymous: `curl.exe -i http://localhost:8081/actuator/prometheus` Expected: 401.
- [ ] Prometheus as ADMIN: `curl.exe -i http://localhost:8081/actuator/prometheus -H "Authorization: Bearer <ADMIN_JWT>"` Expected: 200, metrics text.
- [ ] Unpublished event hidden on the public API: set the test event to DRAFT, then `curl.exe -i http://localhost:8081/api/v1/events/<test id>` Expected: 404. Set it back to PUBLISHED.
- [ ] Availability badge: on http://localhost:5173/events/1 each tier shows an availability badge (e.g. available / sold out), not remaining or total counts. In DevTools Network, the event response has no `remainingQuantity`/`totalQuantity`.
- [ ] No phone number cached: DevTools, Application, Local Storage, `http://localhost:5173`, key `user`. Expected: no phone field.

---

## 4. Degraded modes

### 4.1 Kafka stopped
- [ ] Stop Kafka (`Ctrl+C` in its window) with `/discover` open.
- [ ] Pan the map. Expected: markers still load over HTTP.
- [ ] Badge. Expected: stays "Live" (the WebSocket is to the backend, not Kafka), but publishing an event in the admin UI does not reach the map until Kafka is back. Outbox rows queue and are sent when Kafka returns.
- [ ] `curl.exe -s http://localhost:8081/actuator/health/readiness` Expected: `"status":"DOWN"` with `kafka` DOWN. `kafka` is in the readiness group, so in a hosted setup the platform would take the instance out of rotation even though REST discovery still works. Locally nothing stops; it is only reported.
- [ ] Start Kafka again. Expected: readiness UP; queued changes appear on the map.
- [ ] To see "Live updates paused", stop the backend instead (as in 2.10).

### 4.2 Maps key rejected
- [ ] In `frontend\RAIN-CHEQUE\.env` set `VITE_GOOGLE_MAPS_API_KEY` to a key whose referrer restriction does not include localhost (or an invalid string); restart `npm run dev`.
- [ ] Open `/discover`. Expected: panel "Map unavailable: the Google Maps key was rejected for this site. ..." Restore the key afterwards.

### 4.3 Realtime disabled
- [ ] Set `VITE_REALTIME_ENABLED=false`, restart `npm run dev`. Expected: `/discover` works with no live badge at all, and changes appear only after the map is moved. Restore `true`.

---

## 5. Known gaps and out of scope

| Gap | Effect on testing |
|---|---|
| Overselling: checkout does not check remaining stock | Do not treat a successful over-quantity booking as a discovery bug. Deferred. |
| No profile API | `/profile` cannot save changes to the server. |
| `GET /api/v1/events/cities` does not exist | The city filter on `/events` stays empty or errors; unrelated to `/discover`. |
| Venue coordinates not editable in the UI | Confirmed: the event form takes only a Venue ID and there is no venue controller. Use the SQL in 1.6. Google Places lookup in the organiser form is planned later. |
| Unused Redis dependency | Nothing to test. |

---

## 6. Sign-off

| Field | Value |
|---|---|
| Tester | |
| Date | |
| Build / commit (`git rev-parse --short HEAD`) | |
| Maps key used (yes/no) | |
| Paystack test mode (yes/no) | |

| Section | Pass / Fail / Not tested | Notes |
|---|---|---|
| 1 Preconditions | | |
| 2.1 AC 1 | | |
| 2.2 AC 2 | | |
| 2.3 AC 3 | | |
| 2.4 AC 4 | | |
| 2.5 AC 5 | | |
| 2.6 AC 6 | | |
| 2.7 AC 7 | | |
| 2.8 AC 8 | | |
| 2.9 AC 9 | | |
| 2.10 AC 10 | | |
| 2.11 AC 11 | | |
| 2.12 AC 12 | | |
| 2.13 AC 13 | | |
| 3 Security | | |
| 4 Degraded modes | | |
