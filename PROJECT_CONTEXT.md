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

The design package is in `docs/`, with 17 diagrams available as editable DOT, SVG, and PNG. The initial OpenAPI specification passed validation for 15 paths. The backend implements health checks, device authentication, SOS ingestion, operator sign-in, and realm-scoped incident reads.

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

## Next implementation phase

**B6 · Incident status updates.** Enforce the operator role, realm, CSRF token, allowed transitions, and expected version. Record status history and audit metadata atomically. The Android sender's origin-status endpoint is also needed before the acknowledgement demo.

Android and mesh SDK implementation are still pending. The first device checkpoints are bidirectional offline communication on two phones, a three-phone relay with no direct sender-to-receiver link, and delayed forwarding after a relay restart.

## Project references

- [Development roadmap](docs/16-development-roadmap.md)
- [Backend setup](backend/README.md) and [backend architecture](docs/09-backend-architecture.md)
- [API contract](docs/api/openapi.yaml) and [security design](docs/13-security-and-privacy.md)
- [Mesh protocol](docs/08-mesh-networking-protocol.md) and [competition demo](docs/18-competition-demo-plan.md)
