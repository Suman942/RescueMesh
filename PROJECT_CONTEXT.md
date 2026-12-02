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

The design package is in `docs/`, with 17 diagrams available as editable DOT, SVG, and PNG. The initial OpenAPI specification passed validation for 15 paths. It describes the planned API, while the running B1 service exposes the two health endpoints.

**Backend phase B1 is complete.** The `backend/` directory contains FastAPI, SQLAlchemy, Psycopg, Alembic, a Docker Compose development stack, and a pytest health check. Migration `0001` creates the device identity table. Compose is configured to apply the migration before starting the API.

- `GET /health/live` returns HTTP 200 during a database outage.
- `GET /health/ready` returns HTTP 200 when PostgreSQL is reachable and HTTP 503 during an outage.
- Verified with temporary PostgreSQL that the migration upgrades and downgrades, the model matches the migrated schema, and readiness recovers when PostgreSQL returns. The pytest check passed.
- Compose YAML parsed successfully. Docker was unavailable on the development machine, so the container stack with its configured PostgreSQL 17 image remains unverified.
- `backend/.venv` is available locally and ignored. See the setup guide for commands and database configuration.

## Next implementation phase

**B2 · Device enrollment and authentication.** Use the existing OpenAPI contract to implement invitation-based enrollment, single-use challenges and device token issuance. Build on the `devices` table and add the required Alembic migrations. The phase is complete when a staging device enrolls over HTTPS and a reused enrollment proof is rejected. B3 then adds signed SOS ingestion, duplicate handling, and server receipts.

Android and mesh SDK implementation are still pending. The first device checkpoints are bidirectional offline communication on two phones, a three-phone relay with no direct sender-to-receiver link, and delayed forwarding after a relay restart.

## Project references

- [Development roadmap](docs/16-development-roadmap.md)
- [Backend setup](backend/README.md) and [backend architecture](docs/09-backend-architecture.md)
- [API contract](docs/api/openapi.yaml) and [security design](docs/13-security-and-privacy.md)
- [Mesh protocol](docs/08-mesh-networking-protocol.md) and [competition demo](docs/18-competition-demo-plan.md)
