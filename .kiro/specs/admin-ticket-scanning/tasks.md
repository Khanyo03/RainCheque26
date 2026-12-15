# Kiro Tasks — Admin Ticket Scanning & Check-In

Implement one phase at a time. Inspect the existing project before modifying code.

## Phase 0 — Repository discovery
- [x] Inspect frontend admin routes and route guards.
- [x] Inspect backend User roles/authorities and JWT security.
- [x] Inspect Event, Ticket and Booking entities and repositories.
- [x] Inspect ticket QR generation and exact QR payload currently issued.
- [x] Inspect payment/refund/cancellation states and ticket eligibility rules.
- [x] Inspect any existing check-in field or check-in entity.
- [x] Inspect event-admin assignment/ownership rules.
- [x] Inspect API response and exception conventions.
- [x] Run baseline frontend and backend tests. (Backend 572 run, 0 failures, 23 skipped; frontend 415 passed.)
- [x] Produce a reuse/change report before coding. (Ownership: option A, `event_admin_assignments`.)

Acceptance: Kiro identifies the authoritative ticket model, QR format, admin permission and event ownership checks. No duplicate entities/endpoints are created prematurely.

## Phase 1 — Backend authorisation and API contract
- [x] Confirm existing Event Admin role/authority. (`VENUE_ADMIN`, plus `ADMIN` for all events.)
- [x] Define endpoint contract and result codes. (See `api-contract.md`.)
- [x] Implement backend role enforcement.
- [x] Implement event-level admin authorisation.
- [x] Test that customers and unrelated admins cannot scan. (Scanner access endpoints; the scan endpoint itself gets the same tests in Phase 2.)
- [x] Keep existing public/customer APIs unchanged.

Acceptance: direct customer API calls return 403; admins can access only events they may manage.

## Phase 2 — Ticket validation and atomic check-in
- [x] Reuse existing QR token verification or implement a secure opaque/signed token strategy. (Existing HMAC-signed PDF payload; constant-time comparison added.)
- [x] Validate ticket existence and authenticity.
- [x] Validate event association.
- [x] Validate payment, cancellation, refund and ticket status using existing rules.
- [x] Implement atomic check-in using a transaction and database constraint/conditional update.
- [x] Record server timestamp and admin identity.
- [x] Map expected rejections to documented result codes.
- [x] Add a migration only if current schema lacks required persistence. (Not needed: `used_at` and `validated_by` already exist.)
- [x] Add unit and database integration tests. (H2; PostgreSQL behaviour of the conditional update not yet run.)

Acceptance: valid tickets check in once; invalid/ineligible tickets are rejected; concurrent duplicate scans cannot create multiple successful check-ins.

## Phase 3 — Admin scanner frontend
- [x] Add scanner route inside existing admin route protection. (`/admin/scanner`, `/admin/events/:id/scanner`; "Ticket Scanner" link and per-event scan button in Event Management.)
- [x] Add event selector limited to events managed by current admin. (`GET /admin/scanner/events`.)
- [x] Add camera scanner using a compatible QR library. (`@zxing/browser` 0.2.1 + `@zxing/library` 0.23.0; page is lazy-loaded.)
- [x] Request camera access only after explicit admin action.
- [x] Implement camera selection where supported.
- [x] Implement start, pause, resume and stop controls.
- [x] Stop camera tracks on unmount/navigation.
- [x] Prevent duplicate in-flight scan submissions. (One request at a time; the same QR is ignored for 3 s after its result.)
- [x] Submit decoded payload to backend.
- [x] Display clear accepted/rejected outcomes. (Text headings plus colour; `aria-live="assertive"`.)
- [x] Add accessible permission-denied and camera-error states. (Denied, no camera, in use, insecure context, unsupported browser.)
- [x] Use JSX/JavaScript only; no TSX.
- [x] Add frontend tests. (jsdom with a mocked camera; real-device testing is in Phase 5.)

Acceptance: authorised admin can scan a ticket and see the backend result.

## Phase 4 — Attendance dashboard and history
- [x] Implement attendance summary endpoint. (`GET .../scanner/summary`.)
- [x] Implement paginated recent check-in endpoint. (`GET .../check-ins`, newest first, size capped at 100.)
- [x] Add checked-in, remaining and eligible ticket counts. (Same eligibility rules as the scan endpoint.)
- [x] Refresh counts after successful scan. (Also every 30 s and on demand.)
- [x] Restrict summary/history to authorised event admins.
- [x] Test count correctness and event-level access.

Acceptance: admins see accurate attendance data only for authorised events.

## Phase 5 — Security, resilience and usability
- [ ] Verify customer route access is blocked.
- [ ] Verify customer direct API access is blocked.
- [ ] Verify admin access to another organiser's event is blocked.
- [ ] Verify wrong-event QR rejection.
- [ ] Verify duplicate and concurrent scan behaviour.
- [ ] Verify camera unavailable/denied states.
- [ ] Verify raw QR payload and JWT are not logged.
- [ ] Verify mobile and desktop browser behaviour.
- [ ] Review rate limits and safe error responses.

Acceptance: all security and failure scenarios pass.

## Phase 6 — Regression and deployment
- [ ] Run backend unit and integration tests.
- [ ] Run frontend tests and production build.
- [ ] Run existing booking, payment, ticket issuance and customer ticket-display tests.
- [ ] Verify existing QR codes still work.
- [ ] Update API documentation.
- [ ] Document camera/browser requirements and admin usage.
- [ ] Configure production HTTPS and environment variables.
- [ ] Deploy to test environment and perform an end-to-end entry rehearsal.

Acceptance: scanner is ready for the agreed MVP scope and existing Rain Cheque flows remain intact.

## Definition of Done
- Only authorised Event Admins can access scanner functionality.
- Backend validates scans and performs atomic check-in.
- Duplicate scans are safely rejected.
- Attendance data is accurate and event-scoped.
- Existing ticket issuance and customer QR display continue working.
- Automated tests pass.
- No secrets or raw QR tokens are committed or logged.
- No TypeScript/TSX is introduced.
