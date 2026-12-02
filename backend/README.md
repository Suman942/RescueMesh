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
python -m uvicorn rescuemesh.main:app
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
