# RescueMesh operator web dashboard

[Implementation plan and resources](../docs/10-dashboard-architecture.md)

## Run the demo

From this directory, run `npm ci` and `npm run dev`, then open the local URL Vite prints with `?demo=1`. On the deployed dashboard, choose **Continue as demo operator** on the landing page. You can also use the sample demo account `admin@gmail.com` with password `admin`. Both entry options use synthetic SOS reports and in-memory acknowledgements. Live Realm access uses the operator sign-in. Run `npm run build` to type-check and produce the web assets in `dist/`.

## Run the live operator dashboard

The Render Docker build serves the dashboard at the backend's HTTPS root. Configure the existing OIDC client with that origin's `/auth/callback` and provision the operator's identity in the exercise Realm. Open the root, select **Sign in as operator**, and verify that the queue only contains incidents from the assigned Realm. Open a report to view its details and history, then select **Sign out** to end the RescueMesh session. The identity provider can retain its own login.

For local API development, point `RESCUEMESH_DASHBOARD_DIST` to the absolute `dist/` path before starting FastAPI. Use HTTPS for testing real cookie-based sessions. [Deployment settings](../docs/DEPLOYMENT.md) · [OIDC configuration](../backend/README.md#operator-access)

## End-to-end flow

```mermaid
sequenceDiagram
    participant A as Phone A
    participant B as Phone B
    participant API as RescueMesh on Render
    participant DB as Neon PostgreSQL
    actor O as Operator in browser
    participant IdP as OIDC provider
    A->>B: Relay saved SOS over offline Mesh
    B->>API: Upload original SOS when online
    API->>DB: Store incident and initial status
    API-->>B: Return staging receipt
    O->>API: Open dashboard and start sign-in
    API-->>O: Redirect browser to identity provider
    O->>IdP: Sign in
    IdP-->>O: Redirect browser to HTTPS callback
    O->>API: Complete callback and receive session cookie
    O->>API: Load session, incident queue and details
    API-->>O: Show incidents in the operator Realm
    O->>API: Acknowledge with CSRF token and incident version
    API->>DB: Save status, history and audit entry
    API-->>O: Show Acknowledged
    A->>API: Refresh incident status when online
    API-->>A: Return Acknowledged for the same SOS
```
