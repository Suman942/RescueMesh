# Deployment architecture

![Deployment topology](diagrams/images/15-deployment.svg)

Development uses Docker Compose for PostgreSQL, FastAPI and a local reverse proxy. The React dashboard builds to static assets served by the same HTTPS origin as /v1 in staging. Android devices use the staging TLS base URL and exercise trust keys. The OIDC provider and tile provider are external dependencies.

Staging keeps PostgreSQL on a private service network with a persistent volume. Publish the proxy port only. Inject signing and decryption keys, database credentials and OIDC secrets at runtime. Run Alembic as a release step before traffic is accepted. Health checks gate restarts and readiness. Watch DB checks, sync outcomes, authentication errors and latency with metadata-only logs. Take encrypted snapshots and rehearse a restore. If staging fails, use a local gateway-accessible HTTPS network and a preconfigured demo backend.

One staging instance plus PostgreSQL is sufficient for the proposed workload. Validate TLS trust, proxy body-size limits, CORS assumptions, DB migration, restore and retention before rehearsal.
