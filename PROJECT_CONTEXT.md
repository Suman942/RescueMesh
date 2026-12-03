# RescueMesh project context

Last updated 2 December 2026.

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

**Android direct transport is implemented in `android/`.** The `:mesh-sdk` library exposes Nearby Connections `P2P_CLUSTER` session state, peer discovery, matching-code confirmation, and byte transfer. The `:transport-demo` app provides controls to validate those functions independently of the backend. ADB did not detect physical phones, so the offline radio checkpoint remains open.

**Android participant UI and local test history are implemented in `android/app/`.** Compose and Material 3 screens cover category selection, an optional note, review, confirmation, and Room-backed history. Optional GPS adds coordinates, accuracy, and capture time to a confirmed test request. Room migration 1 → 2 preserves earlier entries. The app is labeled Demo mode. The mesh outbox and backend delivery remain pending.

**Android M3 session controls are implemented.** The participant app can start and stop foreground Nearby discovery, list peers, and connect after both users confirm a matching code. The participant app and transport demo share a test service ID. Certificate-based peer authentication, encrypted SOS forwarding, and physical-device verification still remain.

**Mesh SDK Day 4 is implemented.** The SDK encodes and validates versioned DATA frames and calculates the immutable envelope digest used by the Python backend. The codec is standalone. Peer authentication and forwarding are separate phases.

## Next implementation phase

**Android checkpoint.** M1 and M2 are implemented for local test SOS creation, Room-backed history, and optional GPS. M3 foreground discovery and matching-code pairing are implemented locally. The app and transport demo built successfully, all 12 unit tests passed, and app lint passed. One Moto G31 was available, so two-phone offline verification remains open. The M3 changes were uncommitted at this checkpoint.

**M3 direct drill.** The Mesh tab can send a fixed synthetic SOS fixture to a paired peer using a dedicated demo frame. The receiving app saves it in Room before acknowledging receipt and deduplicates retries by message ID. Pending sends are scoped to the foreground session. Two-phone verification of discovery, receipt, and persistence after restart remains open.

**Resume with M3 authenticated relay.** Run the direct drill on two offline physical phones. Integrate certificate-based peer authentication and the SDK's encrypted SOS envelope, then prove delayed A–B–C delivery after B restarts.

**M4 enrollment client.** The Mesh tab accepts a trusted staging HTTPS origin and one-time invitation. Android Keystore holds the P-256 signing key. The app signs the server challenge and saves the issued registration locally. Verification against a real staging server is pending. Gateway token exchange, authenticated uploads from the durable encrypted outbox, and signed receipt delivery remain open.

**M5 drill delivery display.** History shows local saves. The Mesh tab displays outgoing receipt confirmation independently of incoming saves. A completed radio transfer leaves outgoing receipt unconfirmed until a matching durable ACK arrives. Server acceptance is unavailable for the drill. Durable outbox status and verified server acceptance still depend on M3 and M4.

**M6 recovery and accessibility.** The Android UI offers permission retries and settings shortcuts, GPS recovery, explicit SOS save retry, and reconnect or retry actions for an unconfirmed drill. The README includes offline TalkBack and device recovery checks. Physical checks and pending-upload recovery remain open. Upload recovery depends on the M4 sync path.

**M7 staging status lookup.** An enrolled Android device can request a short-lived device token and use the origin status endpoint to look up its own staged incident by message ID. The panel preserves the last known result during a failed refresh. Automatic refresh on reconnect and status integration with SOS History depend on M4 sync. Live staging and the three-phone end-to-end exercise remain open.

## Project references

- [Development roadmap](docs/16-development-roadmap.md)
- [Backend setup](backend/README.md) and [backend architecture](docs/09-backend-architecture.md)
- [API contract](docs/api/openapi.yaml) and [security design](docs/13-security-and-privacy.md)
- [Mesh protocol](docs/08-mesh-networking-protocol.md) and [competition demo](docs/18-competition-demo-plan.md)
- [Android transport demo](android/README.md)
