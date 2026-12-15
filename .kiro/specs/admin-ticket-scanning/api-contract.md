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

## Implemented in Phase 2

### POST `/api/v1/admin/events/{eventId}/tickets/scan`
Request: `{ "qrPayload": "<decoded QR text>" }` (required, at most 2048 characters; otherwise 400). The payload is the existing PDF QR value, `Base64(ticketId|ticketCode|qrSecret|issuedAt|HMAC-SHA256)`, so tickets already issued keep working. Other request fields are ignored: the server sets the status, time and admin.

Every scan outcome returns 200 with a result code. 401 without a JWT; 403 if the caller may not manage the event; 404 only for an ADMIN and an unknown event.

```json
{
  "result": "VALID_CHECKED_IN",
  "admitted": true,
  "message": "Ticket accepted. Customer checked in.",
  "eventId": 12,
  "ticketReference": "TKT-8F3A21C0B9D4",
  "ticketType": "General Admission",
  "seatNumber": "A12",
  "holderName": "Thandi Mokoena",
  "checkedInAt": "2026-12-20T16:31:07.123456Z"
}
```

Null fields are omitted. Which fields appear depends on the result:

| `result` | When | Fields returned |
|---|---|---|
| `VALID_CHECKED_IN` | Ticket valid, eligible and now checked in | all |
| `ALREADY_CHECKED_IN` | Ticket `USED`, or another scanner won the race | all; `checkedInAt` is the original check-in |
| `INVALID_TICKET` | Bad format or signature, unknown ticket, code or secret mismatch, `EXPIRED` ticket | none |
| `WRONG_EVENT` | Ticket belongs to another event | `ticketReference` only |
| `REFUNDED` | Booking `REFUNDED`, or a payment for the booking is `REFUNDED` | `ticketReference`, `ticketType` |
| `CANCELLED` | Ticket, booking or event cancelled; booking `FAILED` | `ticketReference`, `ticketType` |
| `PAYMENT_NOT_CONFIRMED` | Booking not `CONFIRMED` (for example `PENDING`) | `ticketReference`, `ticketType` |
| `UNAUTHORISED_EVENT` | Caller may not manage the event | returned as HTTP 403, not in a 200 body |

No email, phone or payment details are returned.

**Check-in storage.** Reuses `tickets.status = USED`, `used_at` and `validated_by` (the admin's user ID). There is no new table and no migration. `used_at` holds UTC wall-clock time from Phase 2 onward; values written earlier used the server's local time.

**Duplicate prevention.** The conditional update `TicketRepository.markAsUsed` changes the row only `WHERE status = 'ACTIVE'`. Concurrent scans of one ticket can update it once; the others see 0 rows and get `ALREADY_CHECKED_IN`.

**Logging.** One line per scan with the result code, event ID, ticket ID and admin ID. The QR payload and ticket secret are never logged.

### Legacy `POST /api/v1/tickets/validate` (changed in Phase 2)
Still ADMIN only. The signed QR must now be for the `ticketCode` in the request (400 otherwise), and check-in uses the same conditional update, so concurrent calls cannot both succeed.

## Frontend (Phase 3)

- Routes, both inside `AdminRoute` (customers are redirected to `/dashboard`):
  - `/admin/scanner`: event selector, filled from `GET /api/v1/admin/scanner/events`.
  - `/admin/events/:id/scanner`: scanner for one event. A 403 from `GET .../scanner` shows "Not authorised" and no camera controls.
- Entry points: a "Ticket Scanner" link and a scan button on each row of Event Management (`/admin/events`).
- Camera: `@zxing/browser`. The camera opens only after "Start camera" is pressed, using the back camera by default. Camera selection appears when there is more than one camera. Pause stops sending scans; Stop and leaving the page stop all video tracks.
- Duplicate protection on the client: one scan request at a time, and the same QR text is ignored for 3 seconds after its result. A failed request allows an immediate retry. The backend's conditional update still prevents double check-ins.
- Browser requirements: HTTPS (or `localhost`) and `getUserMedia`. The page explains a blocked permission, a missing camera, a camera in use, an insecure connection and an unsupported browser.

## Implemented in Phase 4

Both endpoints use the same access check as the scanner: 401 without a JWT, 403 if the caller may not manage the event (also for unknown events), and 404 only for an ADMIN and an unknown event.

### GET `/api/v1/admin/events/{eventId}/scanner/summary`

```json
{ "eventId": 12, "totalEligibleTickets": 120, "checkedInCount": 45, "notCheckedInCount": 75,
  "checkInPercentage": 37.5, "generatedAt": "2026-12-20T16:31:07.123Z" }
```

- `checkedInCount`: tickets with status `USED`.
- `notCheckedInCount`: tickets that would still be accepted by the scan endpoint, meaning ticket `ACTIVE`, booking `CONFIRMED` and no `REFUNDED` payment for the booking.
- `totalEligibleTickets` = `checkedInCount` + `notCheckedInCount`. Cancelled, expired, unpaid and refunded tickets are excluded unless they were checked in.
- `checkInPercentage` is rounded to one decimal place; it is 0 when there are no eligible tickets.
- The event's own status is not applied. If the event is cancelled, the scanner rejects every ticket and the event header shows the status.

### GET `/api/v1/admin/events/{eventId}/check-ins?page=0&size=20`
Checked-in tickets, newest first (`size` is capped at 100). Returns a Spring `Page` of:

```json
{ "ticketReference": "TKT-8F3A21C0B9D4", "ticketType": "General Admission", "seatNumber": "A12",
  "holderName": "Thandi Mokoena", "checkedInAt": "2026-12-20T16:31:07.123456Z", "checkedInBy": "Door Staff" }
```

Names only; no email, phone or payment details.

### Frontend (Phase 4)
The scanner page shows an Attendance panel under the scanner: checked in, not yet in, eligible tickets, a progress bar and the 10 latest check-ins. It refreshes after each `VALID_CHECKED_IN`, every 30 seconds (to pick up other scanners' check-ins) and when Refresh is pressed. If a refresh fails, the last numbers stay on screen with a warning.
