# Discovery frontend: location search (Places)

The discovery page can show a "Search location" box in the filters sidebar. It is off by default and has no effect while disabled.

## Enable

1. In `frontend/RAIN-CHEQUE/.env` set:
   ```
   VITE_GOOGLE_MAPS_API_KEY=<your browser key>
   VITE_PLACES_ENABLED=true
   ```
2. In Google Cloud Console, enable **Places API (New)** on the project.
3. In the key's **API restrictions**, allow both **Maps JavaScript API** and **Places API (New)**.
4. Restart the Vite dev server.

Key restrictions (referrers, APIs, quotas, rotation) are described in [google-maps-key.md](google-maps-key.md).

The box renders only when a key is configured and `VITE_PLACES_ENABLED` is exactly `true`.

## Behaviour

- Uses `google.maps.places.PlaceAutocompleteElement` (Places API (New)), loaded with `useMapsLibrary('places')`. The legacy `Autocomplete` widget is not used.
- Suggestions are restricted to South Africa (`includedRegionCodes: ['za']`, `DEFAULT_REGION_CODES` in `PlaceSearch.jsx`).
- Choosing a place fits the map to the place viewport, or pans to the point and zooms to 14 when there is no viewport. The map's idle event then triggers the normal bounds snapshot request; there is no separate fetch.
- A very large place (for example a province) can exceed the 5 degree span limit. The existing "Zoom in to see events" state handles that.
- `APIProvider` is rendered by `EventDiscoveryPage` (only when a key exists) so the map and the search share one Maps API loader.

# Discovery frontend: live updates (WebSocket)

The discovery page can subscribe to the backend's public, read-only STOMP feed so markers can update without a refresh. It is off by default. The backend contract is in [realtime-contract.md](realtime-contract.md).

## Enable

1. Start the backend with `RAINCHEQUE_REALTIME_ENABLED=true` (on by default in the `local` profile). The frontend origin (for example `http://localhost:5173`) must be in both `app.cors.allowed-origins` and `raincheque.realtime.allowed-origins`.
2. In `frontend/RAIN-CHEQUE/.env` set:
   ```
   VITE_REALTIME_ENABLED=true
   # Optional. Empty derives the URL from VITE_API_BASE_URL.
   VITE_REALTIME_URL=
   ```
3. Restart the Vite dev server. For Docker builds pass both as build args.

Live updates are enabled only when `VITE_REALTIME_ENABLED` is exactly `true`, a socket URL can be built, and a Maps key is configured.

## Socket URL

`VITE_REALTIME_URL` wins when set (`ws://`, `wss://`, or `http(s)://`, which is converted). Otherwise the URL is derived from `VITE_API_BASE_URL` (`buildRealtimeConfig` / `deriveRealtimeUrl` in `src/config/realtimeConfig.js`): `http` becomes `ws`, `https` becomes `wss`, the host and port are kept, a trailing `/api` or `/api/vN` is dropped, and `/ws` is appended.

| `VITE_API_BASE_URL` | Socket URL |
|---|---|
| `http://localhost:8081/api/v1` (default) | `ws://localhost:8081/ws` |
| `https://api.example.com/api/v1` | `wss://api.example.com/ws` |
| `https://example.com/backend/api/v1` | `wss://example.com/backend/ws` |
| `/api/v1` (relative) | page origin + `/ws` |

Only the native WebSocket endpoint (`/ws`) is used. All supported browsers have WebSocket, so the SockJS fallback (`/ws-sockjs`) and `sockjs-client` are not included.

## Behaviour

- `src/services/realtimeClient.js` wraps `@stomp/stompjs` 7. It subscribes to `/topic/discovery/events` on every (re)connect and never publishes. Message bodies are parsed with `parseDiscoveryUpdate`; invalid JSON or messages that don't match the contract are logged with `console.warn` and ignored.
- Reconnect is handled by stompjs: first retry after 5 s, then exponential backoff capped at 30 s. Heartbeats are 10 s in both directions, matching the backend.
- `src/hooks/useDiscoveryLiveUpdates.js` starts the client on mount and stops it on unmount. It always calls the latest `onUpdate`, and calls `onReconnect` when a connection comes back after an earlier one (not on the first connect).
- Status indicator in the filters sidebar:

  | Socket status | Shown |
  |---|---|
  | `connected` | "Live", plus "Reconnected. Map refreshed." after a successful reconnect refetch |
  | `disconnected`, `error` | "Live updates paused" with a note that moving the map still refreshes events |
  | `connecting`, `disabled` | nothing |

- The map works from HTTP snapshots whatever the socket status is. If the backend has realtime off, the handshake fails (404), the indicator shows "Live updates paused", and stompjs keeps retrying at the capped interval.
- Updates are applied to the markers as described under [Reconciliation](#reconciliation). A reconnect refetches the snapshot, see [Reconnect](#reconnect).
- Tests force `VITE_REALTIME_ENABLED=false` (`test.env` in `vite.config.js`) so a local `.env` can never make tests open sockets.

## Reconciliation

Each live message is applied to the shown items by `applyLiveUpdate` in `src/utils/liveReconcile.js`, a pure function. `EventDiscoveryPage` calls it from `onUpdate` through `useDiscoverySnapshot().applyToItems`. Markers, the count, the empty state and the info card all follow the updated items. No request is sent.

**Versions.** The page keeps a version map (event id to the highest version seen) in a ref. Every accepted snapshot response merges its items' `version` into the map (the higher value wins), and every message that is not stale records its version, removals and ignored messages included. A late `EVENT_UPSERTED` with an older or equal version after an `EVENT_REMOVED` therefore cannot bring the event back.

| Message | Condition | Result (`reason`) |
|---|---|---|
| any | not a valid contract message | nothing (`ignored-invalid`) |
| `EVENT_UPSERTED` | version lower than known / equal to known | nothing (`ignored-stale` / `ignored-duplicate`) |
| `EVENT_UPSERTED` | inside the area and matches the filters, already shown | replaced in place (`updated`) |
| `EVENT_UPSERTED` | inside and matches, not shown, below the snapshot `limit` | appended (`added`) |
| `EVENT_UPSERTED` | inside and matches, not shown, `limit` reached | nothing; the "Showing first N" note is turned on (`ignored-limit`) |
| `EVENT_UPSERTED` | outside the area or fails the filters, shown | removed (`removed`) |
| `EVENT_UPSERTED` | outside the area / fails the filters, not shown | nothing (`ignored-outside` / `ignored-filtered`) |
| `EVENT_REMOVED` | version lower than known | nothing (`ignored-stale`) |
| `EVENT_REMOVED` | version equal or higher, shown | removed (`removed`); at an equal version removal wins |
| `EVENT_REMOVED` | version equal or higher, not shown | nothing, version recorded (`ignored-duplicate` when equal, `ignored-unknown` when higher) |

**Area and filters.** A message is matched against the bounds and filters of the last request sent, which are what the shown items reflect, not a viewport change still waiting for its debounce. The point check is inclusive and handles bounds that cross the antimeridian (`pointInBounds` in `src/utils/boundsSpan.js`). The filters use the backend rules: exact category, and the event overlaps the date range when `(endTime ?? startTime) >= from` and `startTime <= to`, with `from`/`to` being the local start and end of day from `toQueryFilters`. Events outside the area or filters are picked up by the next snapshot.

**When updates apply.** Only while a snapshot is shown or loading (`success` or `loading`). In the idle, zoom-in and error states messages are dropped; the next snapshot is the source of truth.

**In-flight snapshots.** A snapshot response always replaces the items when it lands, including live changes applied while the request was in flight, and refreshes the version map. The backend broadcasts only after commit, so any change committed before the snapshot query ran is already in the response. A change committed while the query was running can be missing until the next snapshot (the next pan, filter change or reconnect). This is accepted for the MVP.

**Selection.** If the selected event is removed the info card closes (the existing "selection left the items" effect). If it is updated the card shows the new data.

Tests: `src/utils/liveReconcile.test.js` (table-driven cases plus a fixed-seed randomized check that delivery order does not change the result), `src/hooks/useDiscoverySnapshot.test.js`, `src/pages/EventDiscoveryPage.reconcile.test.jsx`.

## Reconnect

The server keeps no message history, so anything broadcast while the socket was down is lost. When `useDiscoveryLiveUpdates` reports a reconnect (`onReconnect`, the second and later connects only), `EventDiscoveryPage` refetches the snapshot instead of relying on missed messages (FR-6, AC 10).

- **What is requested.** The latest viewport bounds the map reported (the last requested bounds, or newer ones still waiting for the bounds debounce) and the current filters. This is the same source a filter change uses.
- **Forced.** The refetch bypasses the duplicate-bounds skip, because the bounds are usually unchanged while the data is not. Any pending debounced bounds request is cancelled first, so the newest viewport is fetched once, not twice.
- **Skipped** when the map has not reported bounds yet, or the date range is invalid (`From` after `To`). The first connect never refetches: the first map idle already requested the snapshot.
- **Result.** The response replaces the items like any snapshot, so events removed while disconnected disappear and events published or changed while disconnected appear.
- **Versions are kept, not reset.** The response merges into the version map with the higher value winning (`mergeSnapshotVersions`). Server versions never decrease, so a kept higher version is never wrong. Resetting would drop the versions of events removed before or during the outage (they are not in the snapshot), so a late upsert at an older or equal version could bring one back.
- **Errors.** A failed refetch puts the page in the normal error state: the error panel with Retry, which re-requests the same bounds and filters.
- **Degraded state.** While the socket is down the indicator shows "Live updates paused" and "Reconnecting. Moving the map still refreshes events." Panning and filtering keep working over HTTP. After a successful reconnect refetch the indicator adds "Reconnected. Map refreshed." in its polite live region; the note goes away when the socket drops again.
- **Background tabs.** There is no separate refetch on `visibilitychange`. If a browser closes the socket in a background tab, stompjs reconnects when it notices (heartbeats are 10 s), and that reconnect refetches. A socket that stays open does not lose messages, so a visibility refetch would only duplicate the request.

Tests: `src/pages/EventDiscoveryPage.reconnect.test.jsx`; the first-connect rule is also covered in `src/hooks/useDiscoveryLiveUpdates.test.js`.
