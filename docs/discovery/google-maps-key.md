# Google Maps browser key: restrictions and operations

The discovery map loads the Maps JavaScript API with `VITE_GOOGLE_MAPS_API_KEY`. Vite inlines every `VITE_*` value into the public JavaScript bundle, so this key is visible to anyone who opens the site. That is normal for a Maps browser key. What protects it is the set of restrictions configured in Google Cloud Console, not secrecy (FR-7). Google's own guidance is to restrict every key by application and by API ([Google Maps Platform security guidance](https://developers.google.com/maps/api-security-best-practices)).

Restrictions are configured in the Cloud Console, not in this repository. The code only documents them, keeps server secrets out of the bundle (see [Leak guard](#leak-guard)), and shows an error panel when Google rejects the key.

## 1. Create a dedicated browser key

1. Cloud Console, **APIs & Services > Credentials > Create credentials > API key**.
2. Name it, for example `raincheque-web-browser`.
3. Use this key only in the frontend. Any server-side Google key (for example a future Geocoding call from the backend) must be a separate key restricted by IP address, kept in backend env vars, and never given a `VITE_` name. Google recommends separate keys per app and platform ([API key best practices](https://developers.google.com/maps/api-security-best-practices)).

## 2. Application restriction: Websites (HTTP referrers)

Under **Application restrictions** choose **Websites** and add one entry per origin:

| Environment | Referrer pattern |
|---|---|
| Local Vite dev | `http://localhost:5173/*` |
| Local via IP (only if you open it this way) | `http://127.0.0.1:5173/*` |
| Local Docker/nginx (only if used) | `http://localhost/*` |
| Render frontend | `https://<your-frontend>.onrender.com/*` |
| Custom domain | `https://www.example.com/*` and `https://example.com/*` |

Notes:
- Keep the trailing `/*`. A pattern without it matches only that exact URL, so `/discover` and other page paths will not be allowed.
- Scheme and port count. `http://localhost:5173/*` does not allow `http://localhost:4173/*` (`vite preview`); add that separately if you use it.
- `*.example.com/*` allows subdomains. Prefer listing the exact hosts you deploy to.
- Remove the localhost entries from the production key if you use a separate dev key (recommended once there is a production deployment).

Google documents the referrer formats on [Use API keys with the Maps JavaScript API](https://developers.google.com/maps/documentation/javascript/get-api-key#restrict_key).

## 3. API restriction

Under **API restrictions** choose **Restrict key** and select only:

- **Maps JavaScript API**, always.
- **Places API (New)**, only when `VITE_PLACES_ENABLED=true`. The search box uses `PlaceAutocompleteElement`, which needs Places API (New), not the legacy Places API.

Do not enable Geocoding, Directions, Distance Matrix, Routes or any other API on this key. The frontend does not call them, and every extra API is something a copied key can be billed for. Each API must also be enabled on the project (**APIs & Services > Library**).

## 4. Map ID

Advanced Markers need a Map ID. Without `VITE_GOOGLE_MAPS_MAP_ID` the app falls back to `DEMO_MAP_ID`, which is meant for development only. For production:

1. Cloud Console, **Google Maps Platform > Map management > Create Map ID**, type **JavaScript**, vector or raster.
2. Set `VITE_GOOGLE_MAPS_MAP_ID=<id>` for the build.

See [Use Map IDs](https://developers.google.com/maps/documentation/get-map-id).

## 5. Quotas and budget

- **Per-day quotas.** For each enabled API, open **APIs & Services > (API) > Quotas & system limits** and lower the requests-per-day limit to a value a little above expected traffic. Where a per-minute or per-user-per-minute limit is offered, cap that too.
- **Budget alert.** **Billing > Budgets & alerts**: create a budget for the project with email alerts (for example at 50%, 90% and 100%). Alerts notify; they do not stop billing, which is why the quotas above matter.

Google describes quota capping in [Manage your cost of use](https://developers.google.com/maps/billing-and-pricing/manage-costs).

## 6. Rotating a leaked or abused key

1. Create a new browser key with the same restrictions (sections 2 and 3).
2. Set the new value as the `VITE_GOOGLE_MAPS_API_KEY` build arg on Render (and in local `.env`) and redeploy. The key is baked in at build time, so a redeploy is required.
3. Confirm the deployed site works with the new key.
4. Delete the old key in **Credentials**. Do not just restrict it further.
5. Check billing and API metrics for the period the old key was exposed.

## 7. Build-time injection on Render

The frontend `Dockerfile` declares `ARG`s for the public `VITE_*` values (API base URL, Maps key, Map ID, map defaults, Places and realtime flags) and passes them to `npm run build`. On Render set them as environment variables for the frontend service so they are available as Docker build args, then trigger a new deploy after any change. See [DEPLOYMENT.md](../../DEPLOYMENT.md).

Never add server secrets (Paystack secret key, JWT secret, database password, webhook secrets) as `VITE_*` values or Dockerfile `ARG`s.

## 8. How to verify

1. **Allowed origin.** Open the deployed `/discover` page. The map loads, with no "For development purposes only" watermark and no errors in the browser console.
2. **Blocked origin.** Serve the same build from an origin not in the list (for example `npx vite preview --port 4174` with a production-only key, or temporarily remove your dev referrer). The browser console shows `RefererNotAllowedMapError` and the page shows: "Map unavailable: the Google Maps key was rejected for this site. Check the key's HTTP referrer and API restrictions."
3. **API restriction.** If Places is enabled but Places API (New) is not allowed on the key, the console shows an `ApiNotActivatedMapError` / `ApiTargetBlockedMapError` style error for Places.

Error names and meanings are listed in [Maps JavaScript API error messages](https://developers.google.com/maps/documentation/javascript/error-messages).

A `curl` request with a wrong `Referer` to the Maps JS loader URL is not a reliable check: the referrer is enforced when the loaded script runs in the browser, and the error is reported in the console, not as an HTTP status. Use the browser check above.

## Frontend behaviour on a rejected key

When Google rejects the key it calls the global `window.gm_authFailure`. `@vis.gl/react-google-maps` 1.10 declares an `AUTH_FAILURE` loading status but never installs that handler, so `DiscoveryMap` does it itself (`useGmAuthFailure` in `src/components/discovery/DiscoveryMap.jsx`). The handler chains any existing one and is removed on unmount. The map is replaced by the error panel above with a link to the events list. A script that fails to load at all (`FAILED` status) shows "Map failed to load. Check the Google Maps key restrictions." The key value is never rendered or logged.

## Leak guard

`src/config/secretLeakGuard.test.js` runs with `npm test` and fails if:
- `src/` or `.env.example` contains `VITE_*SECRET`, `VITE_*PRIVATE`, `VITE_*PASSWORD`, `sk_live_` / `sk_test_`, `whsec_`, or a PEM private key header;
- the `Dockerfile` declares an `ARG` that is not on its allow-list of public `VITE_*` values.

_Content from Google documentation was paraphrased for compliance with licensing restrictions._
