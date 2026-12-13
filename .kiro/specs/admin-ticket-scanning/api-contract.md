# API Contract — Admin Ticket Scanning & Check-In

Adapted from `design.md` §5 to the existing `/api/v1` prefix. All endpoints need a JWT (`Authorization: Bearer ...`).

## Access model (Phase 1, option A)

| Role | Scanner access |
|---|---|
| `ADMIN` | Every event. Manages event admin assignments. |
| `VENUE_ADMIN` | Only events in `event_admin_assignments` (V6). The creator of an event is assigned automatically. |
| `USER` (customer) | None. Route security returns 403 for all `/api/v1/admin/**`. |

Checks run in two layers:
1. `SecurityConfig`: `/api/v1/admin/**` needs `VENUE_ADMIN` or `ADMIN`; `/api/v1/admin/events/*/admins/**` and `/api/v1/tickets/validate` need `ADMIN`.
2. `EventAdminAuthorisationService`: event-level check on every scanner request. A caller without access gets 403 whether or not the event exists. Only `ADMIN` sees 404 for unknown events.

Status codes: 401 unauthenticated, 403 no access (body `{"message":"Access denied"}` in the standard `ErrorResponse` shape), 404 unknown event (ADMIN only).

## Implemented in Phase 1

### GET `/api/v1/admin/scanner/events?page=0&size=20`
Events the caller may scan, newest start time first. `size` is capped at 100. Returns a Spring `Page` of:

```json
{ "id": 12, "title": "Summer Fest", "startTime": "2026-12-20T18:00:00", "endTime": "2026-12-20T23:00:00",
  "status": "PUBLISHED", "venueName": "Green Point Park" }
```

### GET `/api/v1/admin/events/{eventId}/scanner`
Scanner header details for one event (same shape as above). 403 if the caller may not manage the event.

### Event admin assignments (ADMIN only)
- `GET /api/v1/admin/events/{eventId}/admins` returns `[{ "userId", "email", "fullName", "role", "assignedAt" }]`.
- `POST /api/v1/admin/events/{eventId}/admins` with body `{ "email": "door@example.com" }` assigns a `VENUE_ADMIN` or `ADMIN` user. Idempotent (200). 400 for customers or an invalid email, 404 for an unknown user or event.
- `DELETE /api/v1/admin/events/{eventId}/admins/{userId}` removes the assignment. Idempotent (204).

### Legacy `POST /api/v1/tickets/validate`
Restricted to `ADMIN`. Previously open to any authenticated user. Not used by the frontend.

## Planned

### POST `/api/v1/admin/events/{eventId}/tickets/scan` (Phase 2)
Request: `{ "qrPayload": "<decoded QR text>" }`. The payload is the existing PDF QR value, `Base64(ticketId|ticketCode|qrSecret|issuedAt|HMAC-SHA256)`.

Expected scan outcomes return 200 with a result code; access failures return 403.

| `result` | When |
|---|---|
| `VALID_CHECKED_IN` | Ticket valid, eligible and now checked in |
| `ALREADY_CHECKED_IN` | Ticket `USED`, or another scanner won the race |
| `INVALID_TICKET` | Bad signature or format, unknown ticket, code or secret mismatch, `EXPIRED` ticket |
| `WRONG_EVENT` | Ticket belongs to another event |
| `REFUNDED` | The booking's payment is `REFUNDED` |
| `CANCELLED` | Ticket, booking or event cancelled; booking `FAILED` |
| `PAYMENT_NOT_CONFIRMED` | Booking `PENDING` |
| `UNAUTHORISED_EVENT` | Caller may not manage the event (HTTP 403) |

Check-in reuses `tickets.status = USED`, `used_at` (server UTC time) and `validated_by` (admin user ID) through the conditional update `TicketRepository.markAsUsed`.

### GET `/api/v1/admin/events/{eventId}/scanner/summary` and GET `/api/v1/admin/events/{eventId}/check-ins` (Phase 4)
Attendance counts and paginated recent check-ins, with the same event-level access check.
