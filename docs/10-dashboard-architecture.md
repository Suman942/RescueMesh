# Operator web dashboard plan

![Dashboard architecture](diagrams/images/13-dashboard.svg)

## Scope and current state

An operator opens the dashboard in a desktop or tablet browser, signs in, and reviews SOS incidents from their exercise Realm. The first release covers sign-in, an incident queue and details, acknowledgement, and sign-out. FastAPI already exposes the session, incident and status APIs, and Android already has a **Staging incident status** lookup. The web client and staging identity-provider configuration are the remaining pieces to verify. **Acknowledged** means an operator reviewed the incident. Any response or dispatch is a separate operational decision.

## End-to-end flow

[View the operator dashboard sequence diagram](../dashboard_web/README.md#end-to-end-flow).

## Implementation plan

1. **Serve the web client from Render.** Build a React and TypeScript SPA with Vite. Use an assets build stage in the existing backend Dockerfile and serve the compiled client from the existing HTTPS origin. Serve the entry page at `/` so the existing OIDC callback lands in the dashboard. Keep API, auth and health routes routed to FastAPI and verify deep links, reloads and missing assets. The browser speaks to FastAPI, which continues to own the Neon connection.
2. **Wire sign-in, roles and sign-out.** Link to `/auth/login` and read `GET /v1/operators/me` after the callback. Use the backend session cookie and keep the CSRF token in memory. Show a sign-in screen on 401 and a staging configuration message if OIDC is unavailable. Build a CSRF-protected sign-out endpoint that revokes the current session and clears its cookie. The existing operator API provides login and session lookup, and sign-out needs an endpoint. Viewers browse incidents. Operators and admins may update them, subject to backend enforcement.
3. **Build the queue and detail screens.** Use `GET /v1/incidents`, `GET /v1/incidents/summary` and `GET /v1/incidents/{incidentId}`. Show category, priority, current status, received time and SOS message ID. Offer status and category filters, cursor pagination and refresh. Show the note, status history and optional location in the detail view. Include coordinate accuracy and capture time when available. Include keyboard navigation, accessible status feedback, and loading, empty, error and stale-data states.
4. **Wire acknowledgement.** For a received incident, an operator or admin sends `PATCH /v1/incidents/{incidentId}/status` with `X-CSRF-Token`, `status: "acknowledged"` and the current `expectedVersion`. Use the incident ID for the web request and display the original message ID for the phone check. Update the screen from the successful server response. On 409, reload the current incident and let the operator review it again before retrying. Keep notes and precise coordinates out of client logs and analytics.
5. **Test locally, then rehearse on staging.** Cover session expiry, viewer permissions, missing CSRF, stale versions, cross-Realm access and sign-out. Deploy to the same Render service and verify Android enrollment, uploads and health checks still work. Rehearse with synthetic SOS data on two phones. Add a map, additional status controls and notifications after the acknowledgement flow passes.

## Resources required

- **Web development** — Node.js, npm, React, TypeScript and Vite. Use Chromium for browser tests and optionally Playwright for a repeatable rehearsal.
- **Hosting and database** — the existing Render Docker service and Neon PostgreSQL database for staging. Keep Neon credentials and private keys in the backend environment. Use a disposable PostgreSQL database for integration tests. Verify the deployment applies migration `0005` or later for status history.
- **Identity provider** — an OIDC tenant or application that supports Authorization Code, PKCE S256, RS256 ID tokens and `client_secret_basic`. Register the existing Render origin’s `/auth/callback`, configure the provider settings in Render, and provision an operator in the phones’ Realm using the provider’s stable subject. A viewer and a second-Realm account are needed to test access restrictions. [OIDC and provisioning setup](../backend/README.md#operator-access)
- **Test equipment** — Phones A and B enrolled in the same staging Realm with **Prepare offline relay** complete, a browser for the operator, an internet connection for the upload and status checks, and a synthetic SOS to track by message ID.
- **Later map work** — Leaflet and a tile provider approved for the exercise. Review provider terms and location privacy before enabling external map tiles.

## Acceptance checks

- Phone A saves a synthetic SOS offline. Phone B receives the same message ID, goes online, and shows **Accepted by staging**.
- The operator signs in, sees the incident under the correct Realm, and acknowledges it. The detail timeline records the change and a reload still shows **Acknowledged**.
- Phone A comes online and looks up the same SOS message ID in **Mesh → Staging incident status**. The app shows **Acknowledged**.
- A viewer cannot acknowledge, another Realm cannot access the incident, a stale write cannot overwrite a newer update, and a signed-out browser must sign in again.

## Follow-on architecture

React and TypeScript with Vite and Tailwind provide login, summary, list, map and detail views. Route guards are for UX and the backend enforces authorization. A shared API client applies credentials, handles error states and aborts obsolete queries. Filters cover category, priority, status, time and map viewport. Map and list share selection. Show timestamp, coordinate age and accuracy, and gateway-reported hop information as unverified metadata.

Start with 5-second polling while visible, conditional requests using ETags, refresh on focus and capped backoff after errors. Derive new-incident notifications from previously seen IDs, skip alerts on initial load and announce updates politely. On 401, return to login. On 409, reload current incident before applying another status change. Show last successful refresh when stale and preserve the list if tiles fail.

Use Leaflet and an attributed OSM-compatible provider. Prefer staging tiles configured for the exercise and review provider terms before deployment. Precise coordinates should stay within the application data plane. Tile requests use tile coordinates and still disclose viewed areas to the provider. [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/)
