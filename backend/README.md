# RescueMesh backend

The development stack runs FastAPI and PostgreSQL 17. From this directory, run:

```powershell
docker compose up --build
```

Compose waits for PostgreSQL, applies the Alembic migration, then starts the API on `127.0.0.1:8000`. The default database credentials are for this local Compose stack. If you override `RESCUEMESH_DEV_DB_PASSWORD`, use a URL-safe value.

- `GET /health/live` returns 200 when the API responds.
- `GET /health/ready` returns 200 when the API can query PostgreSQL and 503 when it cannot.

For development with an existing PostgreSQL instance, set `RESCUEMESH_DATABASE_URL` to a SQLAlchemy URL using the `postgresql+psycopg` driver. In an active Python 3.12+ virtual environment, run:

```powershell
python -m pip install -e '.[test]'
python -m alembic upgrade head
python -m uvicorn rescuemesh.main:app --no-access-log
```

Run `python -m pytest` from this directory to verify that a database outage affects readiness while liveness remains available.

## Device enrollment

Configure the API process with these variables. Use separate P-256 private PEM keys and keep them outside the repository. Mount the key files into the API container if using Compose.

- `RESCUEMESH_DEVICE_ISSUER` sets the issuer identifier that mobile and API clients trust.
- `RESCUEMESH_DEVICE_SIGNING_KEY_FILE` points to the enrollment and device-token signing key.
- `RESCUEMESH_SOS_ENCRYPTION_KEY_FILE` points to the SOS encryption key. Enrollment returns its public JWK.
- `RESCUEMESH_SOS_ENCRYPTION_EXPIRES_AT` sets the encryption key expiry as an ISO 8601 timestamp with a time zone.

Apply the migrations and issue an invitation with `python -m rescuemesh.create_invite <realm-uuid>` using the same database configuration as the API. The command prints the invitation once. It expires after 24 hours. Without the credential settings, the development stack still serves health checks and returns 503 on device-auth endpoints.

See the [device proof format](../docs/12-api-design.md#device-proof-format) for the Android integration. To run the enrollment integration tests, set `RESCUEMESH_TEST_DATABASE_URL` to a disposable PostgreSQL database and run `python -m pytest`.

## SOS ingestion

Set `RESCUEMESH_RECEIPT_SIGNING_KEY_FILE` to a third P-256 private PEM key, distinct from the device signing and SOS encryption keys. Provision its public key to the device clients for receipt verification. Apply migration `0003` using `python -m alembic upgrade head`.

`POST /v1/sos` accepts one signed envelope. `POST /v1/sync` accepts up to 25 envelopes and reports each outcome in input order. Both require a device access token. Gateways can retry an accepted envelope within the receipt recovery window and receive the original signed receipt.

## Operator access

Apply migration `0004` with `python -m alembic upgrade head`. Register a confidential OIDC client for Authorization Code with PKCE S256, RS256 ID tokens, and `client_secret_basic` token endpoint authentication. Set these environment variables on the API process.

- `RESCUEMESH_OIDC_ISSUER` is the exact issuer value in the ID token.
- `RESCUEMESH_OIDC_AUTHORIZATION_URL`, `RESCUEMESH_OIDC_TOKEN_URL`, and `RESCUEMESH_OIDC_JWKS_URL` are the HTTPS endpoints from the provider configuration.
- `RESCUEMESH_OIDC_CLIENT_ID` and `RESCUEMESH_OIDC_CLIENT_SECRET` identify the confidential client. Keep the secret outside the repository.
- `RESCUEMESH_OIDC_CALLBACK_URL` is the registered HTTPS URL ending in `/auth/callback` on the application origin.

Provision an identity before allowing it to sign in. Use the provider's stable `sub` claim for this client and the assigned exercise realm.

```powershell
python -m rescuemesh.provision_operator <oidc-subject> <realm-uuid> operator
```

Start browser sign-in at `/auth/login`. After the callback, check `GET /v1/operators/me` on the same HTTPS origin. Session cookies require HTTPS. The callback redirects to the application root used by the future web client. Keep callback query strings out of proxy access logs. With OIDC unconfigured, the sign-in endpoints return 503 and device operations remain available.

Signed-in operators can read incidents in their assigned realm through `GET /v1/incidents`, `GET /v1/incidents/summary`, and `GET /v1/incidents/{incidentId}`. The list defaults to 25 items. Reuse the same filters when requesting a subsequent page with `nextCursor`. For polling, send the previous ETag as `If-None-Match` on the list or summary request.

Apply migration `0005` before updating incident status. An operator or admin can acknowledge an incident with `PATCH /v1/incidents/{incidentId}/status`, the session's `X-CSRF-Token`, and a body such as `{"status":"acknowledged","expectedVersion":1}`. Use the version returned by the incident API. If it returns `409`, reload the incident before retrying. The originating device can read the current status and original signed receipt at `GET /v1/devices/me/sos/{messageId}` using its device access token.
