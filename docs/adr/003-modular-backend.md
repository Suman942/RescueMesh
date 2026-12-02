# ADR 003 · Modular backend and polling

**Status** Accepted for MVP.

Use one FastAPI deployment, one PostgreSQL database and a static operator UI served from the same origin. Keep enrollment, ingest, incidents and audit in separate modules. Poll every five seconds while visible and use conditional REST reads.

Independent services and WebSockets increase operational overhead at current scale. Track polling latency and staging workload before considering push subscriptions.
