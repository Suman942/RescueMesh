# Architecture and source trace

- **Android participant app.** Kotlin, Compose and Material 3. MainActivity and RescueScreen use ViewModels and a Room-backed repository. RescueDatabase and checked-in schemas preserve versions 1–8. RescueViewModel handles review/confirmation and optional GPS.
- **Enrollment.** DeviceEnrollment, EnrollmentViewModel and DeviceProof coordinate invitation/challenge, device-key signature, device certificate and short-lived access token. Staging can self-enroll against its configured realm and supports resetting local enrollment.
- **Offline mesh.** NearbyMeshTransport implements foreground P2P_CLUSTER discovery, pairing-code confirmation and bytes. MeshEnvelopeCodec encodes versioned frames. QueuedSosRelay verifies prepared trust material, signed nonces and link binding. The relay persists the original envelope before peer acknowledgement.
- **Online path.** StagingUploadWorker schedules network-constrained upload with WorkManager. StagingUploader reuses the original envelope and message ID. FastAPI validates origin and gateway, decrypts the payload and persists a stable receipt. OriginStatusViewModel retrieves server and operator status.
- **Backend.** FastAPI/Pydantic, SQLAlchemy/Psycopg and Alembic. Relevant modules under backend/rescuemesh are device_auth.py, device_credentials.py, sos.py, incident_queries.py, local_admin.py and operator_auth.py. PostgreSQL stores devices, invites, challenges, incidents, gateway records, status histories, operator sessions and audit records. Alembic revisions 0001–0007 track the schema.
- **Dashboard.** React, TypeScript and Vite. dashboard_web/src/api.ts talks to same-origin operator and incident routes. main.tsx presents list, filters, details and status actions. FastAPI serves the built site. Realm restrictions, role checks, CSRF and optimistic status versioning govern writes.
- **Decisions.** [ADRs](../../../docs/adr/README.md) document controlled flooding as a routing design, modular backend, durable evidence and security. [API contract](../../../docs/api/openapi.yaml) and [queued SOS design](../../../docs/19-queued-sos-relay.md) describe the integration. Delayed three-device forwarding remains a validation gap.

## Figures

- [E053](../EVIDENCE_INDEX.md#e053) · [System](../diagrams/01-system.png) · [DOT source](../diagrams/01-system.dot)
- [E054](../EVIDENCE_INDEX.md#e054) · [Sos flow](../diagrams/02-sos-flow.png) · [DOT source](../diagrams/02-sos-flow.dot)
- [E055](../EVIDENCE_INDEX.md#e055) · [Android](../diagrams/03-android.png) · [DOT source](../diagrams/03-android.dot)
- [E056](../EVIDENCE_INDEX.md#e056) · [Store forward](../diagrams/08-store-forward.png) · [DOT source](../diagrams/08-store-forward.dot)
- [E057](../EVIDENCE_INDEX.md#e057) · [Acknowledgements](../diagrams/10-acknowledgements.png) · [DOT source](../diagrams/10-acknowledgements.dot)
- [E058](../EVIDENCE_INDEX.md#e058) · [Backend](../diagrams/12-backend.png) · [DOT source](../diagrams/12-backend.dot)
- [E059](../EVIDENCE_INDEX.md#e059) · [Dashboard](../diagrams/13-dashboard.png) · [DOT source](../diagrams/13-dashboard.dot)
- [E060](../EVIDENCE_INDEX.md#e060) · [Database](../diagrams/14-database.png) · [DOT source](../diagrams/14-database.dot)
- [E061](../EVIDENCE_INDEX.md#e061) · [Deployment](../diagrams/15-deployment.png) · [DOT source](../diagrams/15-deployment.dot)
- [E062](../EVIDENCE_INDEX.md#e062) · [Security](../diagrams/16-security.png) · [DOT source](../diagrams/16-security.dot)

[Source excerpts](SOURCE_EXCERPTS.md) · E074.
