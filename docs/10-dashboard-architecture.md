# Web dashboard architecture

![Dashboard architecture](diagrams/images/13-dashboard.svg)

React and TypeScript with Vite and Tailwind provide login, summary, list, map and detail views. Route guards are for UX and the backend enforces authorization. A shared API client applies credentials, handles error states and aborts obsolete queries. Filters cover category, priority, status, time and map viewport. Map and list share selection. Show timestamp, coordinate age and accuracy, and gateway-reported hop information as unverified metadata.

Start with 5-second polling while visible, conditional requests using ETags, refresh on focus and capped backoff after errors. Derive new-incident notifications from previously seen IDs, skip alerts on initial load and announce updates politely. On 401, return to login. On 409, reload current incident before applying another status change. Show last successful refresh when stale and preserve the list if tiles fail.

Use Leaflet and an attributed OSM-compatible provider. Prefer staging tiles configured for the exercise and review provider terms before deployment. Precise coordinates should stay within the application data plane. Tile requests use tile coordinates and still disclose viewed areas to the provider. [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/)
