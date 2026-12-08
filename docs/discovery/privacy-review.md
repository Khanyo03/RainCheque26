# Privacy review: public event outputs (FR-7)

Phase 6, task "Review public event DTOs for privacy leaks". Branch `discovery-phase-6`.

Classification: **P** = public by design, **H** = internal but harmless, **S** = sensitive.

## 1. Discovery REST (`/api/v1/discovery/events`, `/nearby`, `/events/{id}`)

`DiscoveryEventSummary` (pinned by `DiscoveryApiContractTest`):

| Field | Class | Reason |
|---|---|---|
| id | P | Event id; needed for details link and live-update matching |
| version | H | Optimistic-lock counter; reveals only how often an event changed. Needed by clients to drop stale WebSocket updates (FR-8) |
| title | P | Shown on card |
| category | P | Shown on card, filter |
| venueName | P | Shown on card |
| startTime / endTime | P | Shown on card, date filter |
| latitude / longitude | P | Venue location (a public place), needed for the marker |
| distanceMeters | P | Derived from the caller's own query point; not stored |
| minPrice | P | "Ticket price when public" (FR-2); active tiers only |
| detailsPath | P | Frontend route |

`DiscoverySearchResponse`: `items`, `count`, `limit`, `truncated` — all H/P (query metadata only).

Not present: organiser/user ids, emails, names, phones, booking/attendee counts, remaining quantities, status, drafts/cancelled (queries filter to published, non-cancelled), venue contact, audit fields, metadata blobs.

Errors (`ErrorResponse`): `timestamp`, `status`, `error`, `message`, `fieldErrors[{field, message}]`. Location validation messages are fixed reason strings from `LocationQueryValidator`; type-mismatch errors return the parameter name and a fixed message, never the raw value. 404 for `/events/{id}` returns a fixed message. — H.

## 2. WebSocket `/topic/discovery/events` (`DiscoveryEventUpdate`)

| Field | Class | Reason |
|---|---|---|
| type | P | EVENT_UPSERTED / EVENT_REMOVED |
| eventId | P | Same as summary id |
| version | H | Ordering / stale-update rejection |
| occurredAt | H | Time of change, UTC |
| summary | P | Exactly `DiscoveryEventSummary` above; null on remove |

Now pinned by `DiscoveryPrivacyContractTest`. The topic is subscribe-only (`ReadOnlyStompInterceptor`) and carries no per-user data.

## 3. Kafka / `event_outbox` (`EventLifecycleMessage` + `EventLifecyclePayload`) — internal

Envelope: `messageId`, `eventId`, `eventType`, `eventVersion`, `occurredAt`, `schemaVersion` — H (routing / idempotency).

| Payload field | Class | Reason |
|---|---|---|
| id, title, category, venueName | P | Same as public summary |
| address | P | Venue street address, city, country — a public place, already public in `EventResponse.venueAddress` |
| latitude / longitude | P | Venue location |
| startDate / endDate | P | UTC |
| ticketPrice | P | Min active tier price |
| status | H | Needed by the projector to remove unpublished/cancelled events |

No organiser, user, email, phone, venue contact or metadata. Outbox row extra columns: `correlation_id` (sanitised request id, H), `last_error` (internal only, never served). Now pinned by `DiscoveryPrivacyContractTest`.

## 4. Pre-existing public endpoints `GET /api/v1/events/**`, `/categories` (`EventResponse`)

| Field | Class | Reason |
|---|---|---|
| id, title, description, shortDescription | P | Event details page |
| venueName, venueCity, venueAddress | P | Public venue location |
| startTime, endTime, category, bannerImageUrl, thumbnailUrl, featured | P | Details page |
| status | H | Internal status; harmless for published events, but see finding F-1 |
| metadata | P | Typed `EventMetadata` only: `ageRestriction`, `weatherPolicy`, `parkingAvailable`, `foodAllowed` — not a free JSON blob |
| minPrice, maxPrice, totalAvailableTickets | P/H | Pricing; availability is normal ticketing info |
| ticketTiers[].id, name, description, price, benefits, active, maxPerUser, minPerUser | P | Needed for checkout |
| ticketTiers[].remainingQuantity, totalQuantity | H/borderline | Reveals sales volume (attendee count = total − remaining). See Q-2 |

Not exposed: `Venue.contactEmail`, `Venue.contactPhone`, `Venue.metadata`, `Venue.capacity`, audit timestamps, organiser data (the `Event` entity has no organiser field). `/categories` returns distinct categories of PUBLISHED events only.

## 5. Error handler (`GlobalExceptionHandler`)

- Generic `Exception` handler returns "An unexpected error occurred" outside the `dev` profile; no stack traces. In `dev` it returns `ex.getMessage()` (acceptable for local only; make sure production never runs with `dev`).
- `sanitizeMessage` additionally hides class names, stack frames, SQL and file paths for 404/file errors.
- Bean-validation errors return field name + constraint message, not the rejected value.
- Auth errors use fixed messages ("Invalid email or password", "Email already registered").

## 6. OpenAPI — dev only; no change.

## 7. Logs

Discovery, location and realtime logs contain event id, version, type, status and exception `toString()` only. No user data, tokens or payload bodies.

## 8. Frontend (report only)

- Places search uses `PlaceAutocompleteElement`; Google receives the typed text and region codes, and `fetchFields` requests only `location` and `viewport`. No user name/email is passed to Google or rendered on the map.
- `localStorage` holds `token` and `user` (written by `AuthContext`, `RegisterPage`, `ProfilePage`; the profile copy includes `phone`). Pre-existing, not touched by discovery. Discovery code does not read or write storage. `sessionStorage` holds `redirectPath` only.

## Findings

| Id | Severity | Channel | Finding | Action |
|---|---|---|---|---|
| F-1 | Medium | `GET /api/v1/events/{id}` (pre-existing) | `EventService.getEventById` has no status filter, so DRAFT and CANCELLED events are readable by id without authentication | **Resolved**: PUBLISHED only, 404 otherwise (see Resolutions) |
| F-2 | Medium | `GET /api/v1/events/search` (pre-existing) | `EventRepository.searchEvents` has no status filter, so drafts appear in public keyword search | **Resolved**: PUBLISHED only |
| F-3 | Low | `EventResponse.ticketTiers[]` (pre-existing) | `remainingQuantity`/`totalQuantity` reveal sales volume | **Resolved**: public `availability` status; counts admin-only |
| F-4 | Low | localStorage (pre-existing) | Cached `user` object includes phone number after profile edit | **Resolved**: cache allow-list + migration |
| F-5 | Info | Error handler | `dev` profile returns raw exception messages | Ensure prod profile is not `dev` |
| — | None | Discovery REST, WebSocket, Kafka | Only public fields; no leaks found | Key sets pinned by tests |

## Fixed

No leak was found in the discovery, realtime or Kafka paths, so no production code changed there. Added `DiscoveryPrivacyContractTest` to pin the `DiscoveryEventUpdate` keys and the Kafka envelope + payload keys.

### Resolutions (follow-up, user decisions on Q-1..Q-4)

- **F-1 resolved.** `GET /api/v1/events/{id}` now calls `EventService.getPublishedEventById`, which returns 404 "Event not found with id: {id}" for DRAFT, CANCELLED and COMPLETED events: the same exception and message as an unknown id. Admin/organiser editing is unaffected: `EventFormPage` already loads through `adminEventService.get` → `GET /api/v1/admin/events/{id}` (restricted to `VENUE_ADMIN`/`ADMIN` by `SecurityConfig`), which still returns any status. Internal callers (`updateEvent`, `deleteEvent`, image upload) keep the unfiltered `getEventById`.
- **F-2 resolved.** `GET /api/v1/events/search` uses the new `EventRepository.searchEventsByStatus(keyword, PUBLISHED)` (same title/description/venue-name match). The other permitAll listings (`/events`, `?category=`, `/upcoming`, `/categories`) already filtered to PUBLISHED. `searchEventsWithFilters` has no controller mapping, so it is not public.
- **F-3 resolved.** All `/api/v1/events/**` responses use `EventService.mapToPublicResponse`: each tier carries `availability` = `AVAILABLE` / `FEW_LEFT` / `SOLD_OUT` (`TicketAvailabilityPolicy`: SOLD_OUT if remaining ≤ 0; FEW_LEFT if remaining ≤ max(`raincheque.events.few-left-min`, default 5; `raincheque.events.few-left-threshold-percent`, default 10, % of total)). `remainingQuantity`, `totalQuantity` and `totalAvailableTickets` are null and omitted from JSON (`@JsonInclude(NON_NULL)`). Admin responses (`/api/v1/admin/events/**`) keep the shared `EventResponse` with exact counts and no `availability`. The frontend (`EventDetailPage`, `EventCard`) shows a status badge and blocks selecting/purchasing SOLD_OUT tiers. Discovery `minPrice` is unaffected (it uses active-tier prices, not counts).
- **F-4 resolved.** `src/utils/userCache.js` keeps only `id`, `email`, `fullName`, `role` in the cached `user` (the fields Navbar, Dashboard, AdminRoute and checkout read). Login (`AuthContext.login`), register and profile save all write through it, and `AuthProvider` migrates an existing cache on load (strips `phone`/`phoneNumber`/anything else). The profile phone field is no longer cached.
- **Q-4 confirmed.** Venue `contactEmail`/`contactPhone` stay private; `PublicEventPrivacyIntegrationTest` asserts they never appear in `/events/{id}`, `/events/search` or `/events` JSON. The dead `event.venue.contact*` rendering was removed from `EventDetailPage`.

Tests: `PublicEventPrivacyIntegrationTest` (404 parity for DRAFT/CANCELLED/COMPLETED, search filtering, public JSON keys, admin draft access with counts, admin 401/403), `TicketAvailabilityPolicyTest` (table + threshold property), two new properties in `EventVisibilityPropertyTest`; frontend tests in `EventDetailPage`, `EventFormPage`, `AuthContext`, `ProfilePage`.

### Remaining gaps found during the fix (not changed)

- **G-1 (booking stock):** `PaymentService.createCheckout` creates a 1-ticket booking without checking or decrementing `remainingQuantity`, and does not check the event status. The UI's SOLD_OUT block is the only guard; the server does not validate stock or reject non-published events at checkout.
- **G-2 (profile API):** there is no backend profile endpoint, so `ProfilePage` cannot read the phone from the API; the field starts empty and "Save" only updates the local cache (pre-existing behaviour).
- **G-3:** `EventsPage` calls `GET /api/v1/events/cities`, which has no mapping (it hits `/{id}` and fails type conversion). Pre-existing.

## Open questions (all answered; see Resolutions)

- **Q-1**: Should public `GET /api/v1/events/{id}` and `/search` return only PUBLISHED events (404 otherwise)? Admin/organiser views already use `/api/v1/admin/events`.
- **Q-2**: Is exposing exact `remainingQuantity`/`totalQuantity` intended, or should the public DTO show only "available / sold out / low"?
- **Q-3**: Should the frontend keep the phone number in the `localStorage` user copy?
- **Q-4**: Venue `contactEmail`/`contactPhone` are not exposed anywhere public today. Confirm that should stay the case.
