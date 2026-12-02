# Backend architecture

![Backend architecture](diagrams/images/12-backend.svg)

FastAPI modules cover enrollment/auth, ingestion/receipts, incidents/status, operator queries and audit/operations. Pydantic validates request size and shapes. SQLAlchemy repositories and Alembic migrations share one PostgreSQL database. Internal boundaries are function interfaces in the modular monolith.

For ingestion, authenticate the gateway, resolve the origin's enrollment record, validate signature and expiry, decrypt and validate SOS, then commit incident, initial status event and audit metadata. Use a unique message ID and compare canonical envelope digest on conflict. Keep the original accepted receipt fields so retries can recover the signed receipt after a lost response. Invalid items get typed item results without rolling back independent valid items.

Operator writes lock the incident or compare the expected version in a transaction. Status history and audit append alongside the update. If the DB is unavailable, respond with 503 and keep device work pending. Liveness tests the process, readiness tests DB and required signing/decryption keys. Polling serves the dashboard MVP. PostgreSQL LISTEN or websockets can be evaluated only if polling misses the latency target.

Keep the proposed Python stack, Docker Compose and Pytest. Use a standard OIDC provider for operator identity instead of implementing password storage.
