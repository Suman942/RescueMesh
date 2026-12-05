# Deployment report

Render Free Docker blueprint, Virginia region. The root Docker context builds the operator web UI into the FastAPI image. Startup can apply Alembic migrations and provision the local administrator. Auto deploy is disabled in the checked-in blueprint. Neon PostgreSQL stores staging data. Evidence [E004](EVIDENCE_INDEX.md#e004), [E016](EVIDENCE_INDEX.md#e016), [E028](EVIDENCE_INDEX.md#e028).

The historical deployment reported “SSL error: certificate verify failed.” Commit 25a5daf installed Debian CA roots and configured OpenSSL trust paths. The runbook retains verify-full TLS. The checkpoint reports readiness and Swagger HTTP 200 and expected rejection of an invalid invitation. Fresh audit requests produced a DNS error, leaving current runtime status and deployed revision unknown. Evidence [E017](EVIDENCE_INDEX.md#e017), [E003](EVIDENCE_INDEX.md#e003), [E051](EVIDENCE_INDEX.md#e051), [E036](EVIDENCE_INDEX.md#e036), [E042](EVIDENCE_INDEX.md#e042).

- [GitHub repository](https://github.com/Suman942/RescueMesh)
- [Staging dashboard](https://rescuemesh-backend-lwri.onrender.com/)
- [Liveness](https://rescuemesh-backend-lwri.onrender.com/health/live)
- [Readiness](https://rescuemesh-backend-lwri.onrender.com/health/ready)
- [Swagger](https://rescuemesh-backend-lwri.onrender.com/docs)
- [Render blueprint](../../render.yaml)
- [Deployment runbook](../../docs/DEPLOYMENT.md)

## Documented environment names

Only names are listed. Use the hosting secret store for database connection details, private keys and initial administrator credentials.

- RESCUEMESH_DATABASE_URL
- RESCUEMESH_DEVICE_ISSUER
- RESCUEMESH_DEVICE_SIGNING_KEY_FILE
- RESCUEMESH_MIGRATE_ON_START
- RESCUEMESH_OIDC_AUTHORIZATION_URL
- RESCUEMESH_OIDC_CALLBACK_URL
- RESCUEMESH_OIDC_CLIENT_ID
- RESCUEMESH_OIDC_CLIENT_SECRET
- RESCUEMESH_OIDC_ISSUER
- RESCUEMESH_OIDC_JWKS_URL
- RESCUEMESH_OIDC_TOKEN_URL
- RESCUEMESH_RECEIPT_SIGNING_KEY_FILE
- RESCUEMESH_SELF_ENROLL_ALWAYS_OPEN
- RESCUEMESH_SELF_ENROLL_LIMIT
- RESCUEMESH_SELF_ENROLL_REALM_ID
- RESCUEMESH_SELF_ENROLL_UNTIL
- RESCUEMESH_SOS_ENCRYPTION_EXPIRES_AT
- RESCUEMESH_SOS_ENCRYPTION_KEY_FILE
- RESCUEMESH_TEST_DATABASE_URL
