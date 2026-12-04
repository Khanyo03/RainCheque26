# Frontend test coverage map (Event Discovery)

Frontend root: `frontend/RAIN-CHEQUE`. Paths below are relative to `src/`. Run with `npm test`.
"Manual" means no automated frontend test covers it; real Google rendering is manual or Phase 7 E2E.

Coverage tooling: `@vitest/coverage-v8` is not installed, so this map comes from a manual review of each discovery source file.

## Acceptance criteria

| AC | Behaviour | Automated frontend tests | Status |
|----|-----------|--------------------------|--------|
| 1 | Open the page, see published events on a map | `pages/EventDiscoveryPage.test.jsx` (renders map container; heading; missing-key notice); `pages/EventDiscoveryPage.snapshot.test.jsx` "requests events for the map bounds and shows the summary"; `components/discovery/EventMarkers.test.jsx` "renders one marker per valid item and skips the rest"; `App.test.jsx` "renders the lazy-loaded discovery page at /discover"; `components/Navbar.test.jsx` "links to /discover for logged-out users" | Automated for wiring. Real map tiles and server-side "published" filtering: manual / Phase 7 E2E |
| 2 | Cancelled and unpublished events not shown | Enforced by the backend. The frontend renders whatever the API returns: `EventMarkers.test.jsx` "removes a marker ... when its item is removed" | Backend tests; frontend only covers removal. Manual / E2E for end to end |
| 3 | Marker selection shows correct public info | `pages/EventDiscoveryPage.card.test.jsx` "shows the card for the clicked marker and hides it on close", "closes the card on Escape", "removes the card when updated items no longer include the selected event"; `components/discovery/EventInfoCard.test.jsx` "renders title, venue, local start time, category and price", "shows a zero price and omits the price line when null", "renders without null/undefined text when optional fields are missing" | Automated |
| 4 | Card opens the existing details page | `EventInfoCard.test.jsx` "links to the details path, falling back to /events/{id}"; `pages/EventDiscoveryPage.navigation.test.jsx` "opens the details route in the same tab from the info card" | Automated |
| 5 | Searching a location or moving the map returns events in the area | Map move: `components/discovery/DiscoveryMap.test.jsx` "reports plain-number bounds on idle"; `pages/EventDiscoveryPage.test.jsx` viewport debounce tests; `hooks/useDiscoverySnapshot.test.js`; `services/discoveryService.test.js`. Place search: `components/discovery/PlaceSearch.test.jsx` "moves the map when the Places element fires gmp-select", `handlePlaceSelect`, `moveMapToPlace`. Near me: `components/discovery/NearMeButton.test.jsx`, `EventDiscoveryPage.states.test.jsx` "near me" tests | Automated with mocked Google. Real Places autocomplete: manual |
| 6 | Category and date filters work individually and together | `pages/EventDiscoveryPage.filters.test.jsx` (category, dates, combined, clear, invalid range); `components/discovery/DiscoveryFilters.test.jsx`; `utils/discoveryFilters.test.js` | Automated |
| 7 | Newly published event appears without refresh | `pages/EventDiscoveryPage.reconcile.test.jsx` "shows a newly published event inside the map area (AC 7)", "ignores a published event outside the map area"; `utils/liveReconcile.test.js` "adds an unknown event inside the bounds"; `services/realtimeClient.test.js` "subscribes to the discovery topic on connect and reports connected", "passes parsed messages to onUpdate and ignores malformed ones" | Automated with a mocked socket. Backend side: see `realtime-tests.md` |
| 8 | Updated event marker reflects new data | `EventDiscoveryPage.reconcile.test.jsx` "updates the marker and the open card (AC 8)"; `liveReconcile.test.js` "updates a shown event in place", "replaces the item data and keeps its position" | Automated |
| 9 | Cancelled event marker is removed | `EventDiscoveryPage.reconcile.test.jsx` "removes a cancelled event and closes its card (AC 9)"; `liveReconcile.test.js` "removes at an equal version (REMOVED wins)", "removes at a newer version" | Automated |
| 10 | Reconnect fetches a fresh snapshot | `pages/EventDiscoveryPage.reconnect.test.jsx` "refetches the same bounds with the current filters on reconnect ...", "recovers a missed removal and a missed publish from the reconnect snapshot (AC 10)", "keeps the version map across a reconnect ...", "shows the error panel with Retry when the reconnect refetch fails", "does not refetch on the first connect"; `hooks/useDiscoveryLiveUpdates.test.js` "calls onReconnect on later connects only, using the latest callback"; `realtimeClient.test.js` "reports disconnected on close and connected again on reconnect" | Automated with a mocked socket. Real network loss: manual / Phase 7 E2E |
| 13 | No TypeScript files introduced | Checked by listing `src` for `*.ts`/`*.tsx`: none found | Manual check (no test) |

The full case × layer matrix for live updates (publish, update, cancellation, duplicate, stale, disconnect, reconnect), backend included, is in `realtime-tests.md`. AC 11 and 12 are backend and regression checks.

## Functional requirements (UI behaviour)

| FR | Behaviour | Tests |
|----|-----------|-------|
| FR-1 | Default centre, no geolocation needed | `DiscoveryMap.test.jsx` "gives Map an id and Johannesburg defaults...", "uses a custom centre and zoom from config"; `config/mapsConfig.test.js`; `EventDiscoveryPage.states.test.jsx` "does not request the position on load..." |
| FR-1 | "Near me" only on user action, with denied, timeout and unavailable handling | `NearMeButton.test.jsx` (success, no map, denied, timeout, unavailable, busy, Permissions API denied/prompt/throwing/missing, no geolocation) |
| FR-1 | Loading, empty, error, zoom-in states | `DiscoveryOverlays.test.jsx` (`errorText` all kinds plus fallback; each overlay); `EventDiscoveryPage.states.test.jsx`; `DiscoveryMap.test.jsx` "shows the error state when status is FAILED/AUTH_FAILURE"; `EventDiscoveryPage.snapshot.test.jsx` "shows an error message without crashing" |
| FR-2 | Markers, clustering, selected pin | `EventMarkers.test.jsx` (valid coordinates, click, single clusterer, removal, coordinate change without duplication, unmount cleanup, selected pin). Visual clustering: manual |
| FR-2 | Concise card with link | See AC 3 and AC 4 |
| FR-3 | Place search where enabled | `PlaceSearch.test.jsx` "is not rendered when placesEnabled is false", "is not rendered without a key...", "shares one APIProvider and renders the labelled search when enabled" |
| FR-3 | Category and date filters, clear action | `DiscoveryFilters.test.jsx`; `EventDiscoveryPage.filters.test.jsx` |
| FR-3 | Search the visible map area | `EventDiscoveryPage.test.jsx` viewport debounce tests (every idle requests the visible bounds) |
| FR-5 | Debounce, no per-pan requests, stale responses ignored, abort | `hooks/useDebouncedCallback.test.js`; `EventDiscoveryPage.test.jsx` "collapses quick idles into one request...", "does not re-request identical bounds", "shows only the last bounds results when the first response is slow"; `useDiscoverySnapshot.test.js` (supersede and unmount abort); `utils/boundsSpan.test.js` |
| FR-6 | Live markers reconciled by id and version; reconnect refetch | See AC 7 to 10 and `realtime-tests.md` |
| FR-7 | Only public fields; key not leaked | Backend responsibility. Missing-key notice: `EventDiscoveryPage.test.jsx`. Referrer restriction: manual |
| FR-8 | Degraded state when the socket is down; map still works over HTTP | `EventDiscoveryPage.live.test.jsx` "shows "Live" when connected and "Live updates paused" when disconnected or in error"; `EventDiscoveryPage.reconnect.test.jsx` "keeps loading events over HTTP when the map moves while the socket is down (FR-8)"; `realtimeClient.test.js` "reports error on a STOMP ERROR frame ...", "reports error when the handshake fails ..." |

## Manual / Phase 7 E2E

- Real Google Maps rendering, tiles, clustering visuals and Places autocomplete with a real key.
- Browser geolocation prompt behaviour in real browsers.
- End to end check that cancelled and unpublished events do not appear.
