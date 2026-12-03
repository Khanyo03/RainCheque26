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

The box renders only when a key is configured and `VITE_PLACES_ENABLED` is exactly `true`.

## Behaviour

- Uses `google.maps.places.PlaceAutocompleteElement` (Places API (New)), loaded with `useMapsLibrary('places')`. The legacy `Autocomplete` widget is not used.
- Suggestions are restricted to South Africa (`includedRegionCodes: ['za']`, `DEFAULT_REGION_CODES` in `PlaceSearch.jsx`).
- Choosing a place fits the map to the place viewport, or pans to the point and zooms to 14 when there is no viewport. The map's idle event then triggers the normal bounds snapshot request; there is no separate fetch.
- A very large place (for example a province) can exceed the 5 degree span limit. The existing "Zoom in to see events" state handles that.
- `APIProvider` is rendered by `EventDiscoveryPage` (only when a key exists) so the map and the search share one Maps API loader.
