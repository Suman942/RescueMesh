# RescueMesh operator web dashboard

[Implementation plan and resources](../docs/10-dashboard-architecture.md)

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
