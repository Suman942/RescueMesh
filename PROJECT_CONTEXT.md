# RescueMesh project context

Last updated 3 December 2026.

## Objective and scope

RescueMesh is an offline-first emergency communication prototype for the Build with Codex competition. Nearby Android phones relay SOS messages across intermittent contacts. A phone with internet access uploads pending messages to the backend.

- The **Android mobile app** is the MVP frontend. The reusable mesh SDK and FastAPI backend have separate implementation tracks. Backend implementation started first.
- The **web operator dashboard** is a follow-on client. The competition demo uses an authenticated staging API client for operator actions and shows the acknowledgement in the Android app.
- The roadmap targets 24 development days at 3–4 hours per day. Use synthetic incidents for the exercise.
- Local persistence, peer receipt, server acceptance, and operator acknowledgement are distinct states. Delivery depends on radio contact and eventual gateway availability.
- The SDK uses Nearby Connections for direct links and implements bounded multi-hop forwarding, durable storage, duplicate suppression, expiry, and acknowledgements itself.

## Progress

The design package is in `docs/`, with 17 diagrams available as editable DOT, SVG, and PNG. The initial OpenAPI specification passed validation for 15 paths. The backend implements health checks, device authentication, SOS ingestion, operator sign-in, and incident reads and status updates.

**Backend phase B1 is complete.** The `backend/` directory contains FastAPI, SQLAlchemy, Psycopg, Alembic, a Docker Compose development stack, and a pytest health check. Migration `0001` creates the device identity table. Compose is configured to apply the migration before starting the API.

- `GET /health/live` returns HTTP 200 during a database outage.
- `GET /health/ready` returns HTTP 200 when PostgreSQL is reachable and HTTP 503 during an outage.
- Verified with temporary PostgreSQL that the migration upgrades and downgrades, the model matches the migrated schema, and readiness recovers when PostgreSQL returns. The pytest check passed.
- Compose YAML parsed successfully. Docker was unavailable on the development machine, so the container stack with its configured PostgreSQL 17 image remains unverified.
- `backend/.venv` is available locally and ignored. See the setup guide for commands and database configuration.

**Backend phase B2 is implemented and verified locally.** Migration `0002` adds hashed enrollment invitations and 60-second device challenges. The API verifies ES256 device proofs and issues signed device certificates and short-lived access tokens. An administrative CLI creates single-use invitations. Local PostgreSQL tests passed for enrollment, proof replay, concurrent invitation use, expiry, and revocation. Enrollment by a physical Android device over staging HTTPS is still pending.

**Backend phase B3 is implemented locally.** Migration `0003` adds incidents, initial status history, gateway relay records, and ingestion audit metadata. The gateway submits through `POST /v1/sos` or `POST /v1/sync`. The backend checks gateway authorization and the origin signature, decrypts the SOS payload, and stores the original signed receipt. The PostgreSQL tests cover competing gateways, identical receipts, signature tampering, invalid payloads, and mixed batch results. Android-to-staging gateway upload remains pending.

**Backend phase B4 is implemented locally.** Migration `0004` adds operator identities, roles and exercise realms, single-use OIDC login state, and server-side sessions. The API supports OIDC Authorization Code with PKCE S256 and exposes the current role, realm, and CSRF token through `/v1/operators/me`. Tests use local PostgreSQL and a simulated identity provider. Staging verification with a real provider remains pending.

**Backend phase B5 is implemented locally.** Incident list, summary, and detail reads use the signed-in operator's realm. The API supports category, priority, status, received-time, and map-bounds filters, signed cursor pagination, and private conditional responses for list and summary polling. Cross-realm incident IDs return 404. No new database migration is required.

**Backend phase B6 is implemented locally.** Operators can acknowledge incidents and advance their status within their exercise realm. Each authorized change checks the incident version and commits the status, actor-linked history, and audit record together. The originating device can retrieve its own SOS status and original signed server receipt. Migration `0005` adds the status history actor reference.

**Android direct transport is implemented in `android/`.** The `:mesh-sdk` library exposes Nearby Connections `P2P_CLUSTER` session state, peer discovery, matching-code confirmation, and byte transfer. The `:transport-demo` app provides controls to validate those functions independently of the backend. The participant-app offline drill passed on two physical phones.

**Android participant UI and local test history are implemented in `android/app/`.** Compose and Material 3 screens cover category selection, an optional note, review, confirmation, and Room-backed history. Optional GPS adds coordinates, accuracy, and capture time to a confirmed test request. Room migration 1 → 2 preserves earlier entries. The app is labeled Demo mode. Enrolled devices save a signed, encrypted outbox entry and can upload it to staging directly.

**Android M3 session controls are implemented.** The participant app can start and stop foreground Nearby discovery, list peers, and connect after both users confirm a matching code. The participant app and transport demo share a test service ID. Matching-code pairing and the practice drill passed on physical phones. Certificate-based peer authentication and encrypted SOS forwarding remain pending.

**Mesh SDK Day 4 is implemented.** The SDK encodes and validates versioned DATA frames and calculates the immutable envelope digest used by the Python backend. The codec is standalone. Peer authentication and forwarding are separate phases.

## Current checkpoint

- The Render Free service is live at https://rescuemesh-backend-lwri.onrender.com with Neon PostgreSQL on the existing production branch. Readiness and Swagger returned HTTP 200, and the hosted API rejected an invalid invitation as expected. Render remains configured separately from the GitHub branch updates.
- On GitHub, main and codex/render-neon were both verified at commit be32259, which includes automatic origin-device upload and the relay diagrams.
- Two physical phones passed the offline practice drill. A confirmed B saved the Supplies drill, and B still showed it in History after a force-stop and restart. This practice message is separate from a participant-entered SOS.
- Physical-device staging enrollment and offline SOS queue persistence passed. The enrolled phone saved a signed, encrypted SOS to Room while offline, and it remained queued after restart.
- A direct manual upload of a Supplies test SOS passed. History showed **Accepted by staging**, and the message ID lookup showed **Received by server**. The same phone also passed automatic upload after reconnect without tapping Upload.
- WorkManager schedules unique, network-constrained upload work. Manual upload shares the same uploader. Retries reuse the message ID and signed envelope, and History updates after the HTTPS receipt is stored. The Android build, app and SDK unit tests, and lint passed. The backend suite passed 16 local tests.
- To build the Android staging APK, pass `-PrescueMeshStagingUrl=https://rescuemesh-backend-lwri.onrender.com` to Gradle. Use synthetic SOS data for tests.

## Next implementation phase

The first-hop relay is implemented locally. Both enrolled phones prepare the certificate verifier while online, then authenticate each other offline using the Nearby link binding and signed nonces. A sends the original queued SOS, B commits the encrypted envelope before acknowledging, and A's History records **Received by a peer**. B queues the same envelope for upload when it goes online. Android build, app and SDK unit tests, lint, and 17 local backend tests passed.

Deploy the backend peer-trust endpoint and run the first-hop test on two physical phones. Delayed A–B–C forwarding after B restarts and independent verification of signed receipts before mesh propagation remain pending.

Live operator acknowledgement remains pending. Configure the staging OIDC provider and operator, acknowledge a synthetic incident through the operator API, and verify the origin phone shows **Acknowledged by operator**.

## Project references

- [Development roadmap](docs/16-development-roadmap.md)
- [Backend setup](backend/README.md) and [backend architecture](docs/09-backend-architecture.md)
- [API contract](docs/api/openapi.yaml) and [security design](docs/13-security-and-privacy.md)
- [Mesh protocol](docs/08-mesh-networking-protocol.md) and [competition demo](docs/18-competition-demo-plan.md)
- [Android transport demo](android/README.md)
- [Queued SOS relay plan and flow diagrams](docs/19-queued-sos-relay.md)
- [Render and Neon deployment guide](docs/DEPLOYMENT.md)
