# Root cause analysis

The previous nearby practice workflow stored exercise data locally. That path did not produce a backend incident, so realm filters and dashboard refresh could not surface it. The backend incident model also lacked a drill classification. The new mobile drill entry point deliberately uses the authenticated SOS outbox and a signed, encrypted payload marker.

A phone History entry marked as saved locally may still lack a sealed outbox frame. Expired credentials prevent sealing. The app retains the local record and explains that enrollment must be renewed before saving a new request for upload. Accepted backend records still require an administrator in the matching realm.

```mermaid
flowchart LR
  A[Android mobile drill] --> B[Room record and sealed outbox]
  B --> C[Existing gateway or internet sync]
  C --> D[FastAPI validates envelope]
  D --> E[Neon incident with drill kind]
  E --> F[Realm-scoped administrator dashboard]
  G[Reviewer session] --> H[Synthetic fixtures and session overlay]
```
