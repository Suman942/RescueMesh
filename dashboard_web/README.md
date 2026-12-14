# RescueMesh operator web dashboard

[Implementation plan and resources](../docs/10-dashboard-architecture.md)

## Run the live operator dashboard

The Render Docker build serves the dashboard at the backend's HTTPS root. [Set up the local administrator](../backend/README.md#set-up-the-local-administrator) or configure OIDC sign-in for the operator. The queue shows incidents from the signed-in account's Realm. Open a report to view its details and history, then select **Sign out** to end the RescueMesh session.

Administrators use **Incidents** to view Realm-wide counts, filter SOS reports and manage incident status. In **Devices**, active and inactive refer to enrollment and certificate validity. Last seen, last sync and reported relay hops are shown when the backend supplies them. Times use the browser's timezone.

The active production view refreshes about every 25 seconds when the page is visible. It backs off during failures and keeps the last successful result. Offline SOS reports first need internet synchronization before they can appear in the dashboard. Reviewers use their separate synthetic workspace.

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
