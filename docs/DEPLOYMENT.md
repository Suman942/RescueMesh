# Deploy RescueMesh on Render and Neon

This setup uses one Render Free Docker web service and the existing Neon **RescueMesh → production** branch in AWS Ohio. Select **Virginia** on Render. Expected hosting cost is **$0 per month within the free allowances**. Keep both services on their Free plans and review usage in each dashboard.

```mermaid
flowchart LR
    A[Android phone A] <-->|Offline practice drill| B[Android phone B]
    A -->|HTTPS enrollment and status lookup| API[Render Free · FastAPI and Uvicorn]
    API -->|Verified TLS · SQLAlchemy and Psycopg| DB[Neon PostgreSQL · production]
    Git[GitHub · RescueMesh] -->|Docker build| API
```

## Neon connection

1. In the [Neon Console](https://console.neon.tech/), open **RescueMesh**, select **Connect**, and choose the existing **production** branch, database, and a role with permission to manage the RescueMesh schema.
2. Turn **Connection pooling** off in the connection dialog to obtain the direct endpoint. Copy the connection string privately. Keep its percent-encoded credentials and other URL parameters. Change the scheme from `postgresql://` to `postgresql+psycopg://`, set `sslmode=verify-full`, and add `sslrootcert=system`. Enter the result only in Render's environment editor. Keep `channel_binding=require` if Neon supplies it. The Docker image installs Debian's CA certificates and sets `SSL_CERT_FILE` and `SSL_CERT_DIR` so the OpenSSL bundled with Psycopg can find them.
3. Render uses one Uvicorn worker with a small SQLAlchemy pool of two retained connections and two overflow connections. The app checks connections before reuse and can reconnect after Neon wakes. The migration uses a separate, unpooled connection. PostgreSQL stays on Neon and credentials stay on the backend.

## Render service

1. In the [Render Dashboard](https://dashboard.render.com/), select **New → Web Service**, connect the existing GitHub repository **Suman942/RescueMesh**, and select the `codex/render-neon` branch.
2. Select **Docker**, **Virginia**, and **Free**. Leave **Root Directory** blank to use the repository root. Set **Dockerfile Path** to `./backend/Dockerfile`, **Docker Build Context Directory** to `.`, and **Health Check Path** to `/health/live`. The Docker build uses both `dashboard_web` and `backend`. Update these paths on an existing Render service before deploying this version. Leave **Docker Command** and **Pre-Deploy Command** empty. Disable automatic deploys if you want to deploy only after reviewing a change. The repository also provides [a Blueprint](../render.yaml) for these settings. If creating the service via Blueprint, add the three Secret Files in the service dashboard before the first successful startup.
3. In **Advanced → Environment Variables** and **Secret Files**, configure the entries below. Use three separate P-256 private PEM files. Store a secure copy outside the repository so redeploys keep the same signing and encryption identity.

- `RESCUEMESH_DATABASE_URL` is the Neon SQLAlchemy URL prepared above.
- `RESCUEMESH_MIGRATE_ON_START` is `true`.
- `RESCUEMESH_DEVICE_ISSUER` is a stable issuer identifier such as `rescuemesh-render-staging`.
- `RESCUEMESH_DEVICE_SIGNING_KEY_FILE` is `/etc/secrets/device-signing.pem`. Add a Secret File named `device-signing.pem`.
- `RESCUEMESH_SOS_ENCRYPTION_KEY_FILE` is `/etc/secrets/sos-encryption.pem`. Add a Secret File named `sos-encryption.pem`.
- `RESCUEMESH_SOS_ENCRYPTION_EXPIRES_AT` is a future ISO 8601 time including the time zone. Set it beyond the planned exercise window.
- `RESCUEMESH_RECEIPT_SIGNING_KEY_FILE` is `/etc/secrets/receipt-signing.pem`. Add a Secret File named `receipt-signing.pem`.

Operator access additionally requires all seven settings below and a confidential OIDC client configured for Authorization Code with PKCE S256 and `client_secret_basic`. Register the exact Render HTTPS URL plus `/auth/callback` as its redirect URI. You can leave all seven absent while testing device enrollment and the outbox.

- `RESCUEMESH_OIDC_ISSUER`
- `RESCUEMESH_OIDC_AUTHORIZATION_URL`
- `RESCUEMESH_OIDC_TOKEN_URL`
- `RESCUEMESH_OIDC_JWKS_URL`
- `RESCUEMESH_OIDC_CLIENT_ID`
- `RESCUEMESH_OIDC_CLIENT_SECRET`
- `RESCUEMESH_OIDC_CALLBACK_URL`

4. Deploy and watch **Logs**. The Docker entry point runs `alembic upgrade head`, then starts Uvicorn on `0.0.0.0:$PORT` with request access logs disabled. The migration serializes overlapping starts with a PostgreSQL transaction lock. It applies pending upgrades without resetting the database. Local Docker Compose still uses its separate migration container.
5. Copy the actual **HTTPS URL** from the service overview. Verify `/health/live` and `/health/ready` both return HTTP 200. Open `/docs` for Swagger. The readiness check queries Neon. The Render liveness probe leaves Neon idle when there are no requests.

## Migration and invitation verification

From `backend/`, in the existing backend virtual environment, supply the same Neon database URL via the environment without displaying it or saving it in shell history. In PowerShell 7, `Read-Host -MaskInput` masks entry. Clear the shell variable after the administrative commands.

```powershell
$env:RESCUEMESH_DATABASE_URL = Read-Host -MaskInput 'Neon SQLAlchemy URL'
python -m alembic current
python -m alembic check
python -m rescuemesh.create_invite <exercise-realm-uuid>
Remove-Item Env:RESCUEMESH_DATABASE_URL
```

The expected revision is `0006 (head)`. The invitation is printed once and expires after 24 hours. Give it only to the intended phone owner. For a new exercise realm, obtain a UUID with `[guid]::NewGuid()`. Use the same realm for the phones and any operator. A test run with pytest uses a disposable database via `RESCUEMESH_TEST_DATABASE_URL`.

### One-tap staging enrollment

Automatic enrollment is closed by default. For open enrollment on staging, set these environment variables in Render and redeploy.

- `RESCUEMESH_SELF_ENROLL_REALM_ID` is the shared exercise UUID. Reuse the Realm of any phones that should relay with newly enrolled phones.
- `RESCUEMESH_SELF_ENROLL_ALWAYS_OPEN` must be `true`. In this mode the backend ignores the exercise cutoff and device cap. There is no total device limit. The server issues invitations for up to 30 distinct device IDs per UTC minute in that Realm. If the limit is reached, retry the following minute.

Use a dedicated staging Realm. Anyone who can reach the endpoint can enroll in the configured Realm while this mode is enabled. To close automatic enrollment, remove both `RESCUEMESH_SELF_ENROLL_ALWAYS_OPEN` and any supervised window variables, then redeploy. Previously issued device certificates remain valid until expiry unless revoked.

For supervised enrollment instead, leave `RESCUEMESH_SELF_ENROLL_ALWAYS_OPEN` unset and configure the following variables.

- `RESCUEMESH_SELF_ENROLL_REALM_ID` is the shared exercise UUID. Reuse the existing exercise realm if you want a new phone to relay with a phone that is already enrolled.
- `RESCUEMESH_SELF_ENROLL_UNTIL` is an ISO 8601 timestamp with a time zone. Choose a time within the next hour.
- `RESCUEMESH_SELF_ENROLL_LIMIT` is the number of distinct phones that may request a code in that window. Use `2` for two new phones, or `1` if one is already enrolled.

On each new phone, stay online and open **Mesh → Staging device enrollment → Enroll automatically**. The app uses the saved or build-configured HTTPS origin, requests a two-minute device-bound invitation, and submits it through the existing enrollment challenge. It shows **Enrolled at** on success. The app handles the invitation in the background, and the backend stores it as a hash. Within the same issuance window, a repeat request by the same phone replaces its unused code without claiming a second slot.

```mermaid
sequenceDiagram
    actor Owner as Phone owner
    participant App as RescueMesh
    participant API as Staging API
    Owner->>App: Tap Enroll automatically
    App->>API: Request invitation for this phone
    API->>API: Check enrollment mode and issuance limit
    API-->>App: Return short-lived invitation
    App->>API: Request challenge with invitation and public key
    API-->>App: Return challenge
    App->>API: Send signed proof
    API-->>App: Return device certificate
    App-->>Owner: Show Enrolled at
```

The public endpoint admits any client that claims an available slot during the window. Use a short window for a supervised staging exercise, then let it expire or remove the settings. Enrollment with a manually issued invitation uses its existing access rules.

## Android staging and hosted smoke checks

1. From `android/`, run `./gradlew.bat :app:assembleDebug` in PowerShell. Debug builds default to the RescueMesh Render HTTPS origin. Set `"-PrescueMeshStagingUrl=$stagingUrl"` when packaging a staging release or selecting a different verified HTTPS origin. The debug APK is `android/app/build/outputs/apk/debug/app-debug.apk`.
2. Open `/health/ready` on the phone before enrolling. In **Mesh → Staging device enrollment**, tap **Enroll automatically** and verify that the panel says **Enrolled at**. If a submission times out after the server might have accepted it, check enrollment with the operator before trying again.
3. Disable internet, save an **Evacuation** test SOS, and check **Queued locally for mesh delivery** in History. Restart the app and confirm the same entry remains. Repeat the independent two-phone drill offline.
4. For hosted API sync, use signed and encrypted **synthetic** fixtures following [the API contract](api/openapi.yaml) and [the local integration suite](../backend/tests/test_device_auth.py). Get a device token, submit through `/v1/sos` or `/v1/sync`, and repeat the same signed envelope. Check that both accepted submissions identify the same incident and signed receipt and that an unauthorized request is rejected. Android forwarding and automatic gateway sync remain separate work.
5. For operator verification, configure OIDC and provision the operator with `python -m rescuemesh.provision_operator <subject> <realm-uuid> operator`. Sign in at `/auth/login`, confirm the realm using `/v1/operators/me`, and use the incident version and CSRF token to acknowledge a synthetic incident. Confirm the origin status and check that a stale version or cross-realm request cannot update it. [Backend API usage](../backend/README.md)
6. Leave the deployment idle long enough for Render and Neon to sleep. Open `/health/ready` again and allow up to about a minute for Render. Check the same incident and receipt after waking, or restart the service and repeat the persistence check.

### Reset Android enrollment

Debug builds expose **Mesh → Staging device enrollment → Reset Enrollment** when the phone has a local device identity. For a dedicated staging APK built from the release variant, enable it with `-PrescueMeshAllowEnrollmentReset=true`. Confirm the reset, verify the Mesh session stops, then check that **Not enrolled** appears. Tap **Enroll automatically** while online and confirm it enrolls against the same staging server. Run **Prepare offline relay** again and check that saved SOS entries and receipts are still present in **History**.

The reset removes the local device UUID, certificate, saved relay trust and enrollment key. Previously signed SOS messages keep their original identity. A new identity cannot send the old identity’s queued SOS directly or look up its incident status as the origin.

Server revocation is a separate action for an authorized staging administrator. Identify the old `devices` row by its device UUID and Realm and set `revoked_at` through the administrative process while retaining the row and its SOS records. Local reset never changes server records. The backend checks revocation when issuing device tokens and accepting SOS traffic. Offline peers validate the cached issuer, Realm, certificate and expiry, so a server-side revocation does not reach an offline peer immediately.

## Free-tier limits and troubleshooting

- Render provides 750 free instance hours per workspace per calendar month. A free web service sleeps after 15 minutes without inbound traffic and can take about a minute to wake. Free services lack persistent disks and dashboard shells. Review bandwidth and build allowances and avoid always-on keepalive requests. [Render free tier](https://render.com/docs/free)
- Neon's current Free allowance includes 100 CU-hours per project per month and 1 GB of database storage per project. Check scale-to-zero behavior and current consumption in the project dashboard before rehearsing. [Neon Free plan](https://neon.com/blog/neon-free-plan-1-gb-per-project)
- If the deploy fails before startup, inspect the build context, the Neon URL scheme and TLS parameters, and whether the Render Secret File names match the configured paths. Open `/health/ready` after a cold start if liveness is up and the database is still waking. A persistent readiness error warrants checking connectivity and Neon usage.
- For `SSL error: certificate verify failed`, deploy the latest commit with a fresh Docker build. Keep `sslmode=verify-full` and `channel_binding=require` and check for overrides of `SSL_CERT_FILE` or `SSL_CERT_DIR` in Render. If needed, replace only the Render URL's `sslrootcert=system` parameter with `sslrootcert=/etc/ssl/certs/ca-certificates.crt` to pass the installed CA bundle directly to libpq. Keep the exact Neon DNS hostname so hostname verification works. On your workstation, continue using its own trusted CA store.
- If a migration fails, check the selected branch and role, inspect `alembic current`, and resolve the error before retrying. Preserve the existing schema and data. Run upgrades against the intended staging database only.
- If enrollment returns a credentials error, check the three key files and expiry, verify the service's precise HTTPS origin, and issue invitations against the same Neon branch. Android allows a longer read timeout for first requests after a cold start. Wake the service before starting the live demo.

## Roll out the local reviewer demo

1. In Render, open the existing RescueMesh web service and verify which Neon branch and database its `RESCUEMESH_DATABASE_URL` targets. Compare the endpoint and database name privately against the intended staging target. Keep the URL and database credentials out of screenshots and logs.
2. In the service's Environment settings, set `RESCUEMESH_MIGRATE_ON_START=true` and `RESCUEMESH_DEMO_ENABLED=true`. Set `RESCUEMESH_DEMO_PASSWORD` to a strong password stored in an approved password manager. Enter it directly in the Render environment and share it with reviewers through a private channel. Use the existing password if this database has already been seeded. Keep it out of Git, build arguments, URLs and command history.
3. Apply the environment settings and deploy the approved revision on the existing service. Leave its service name and auto-deploy settings as configured. Confirm that Render reports the approved commit and that startup completes. Startup runs Alembic before provisioning the demo identity. If migration or provisioning fails, inspect the startup error privately and check the Neon target, migration privileges and configured password before retrying. For manual provisioning and disabling, see [the backend setup guide](../backend/README.md#set-up-the-local-reviewer-demo).
4. Open `/health/live` and `/health/ready` on the service's HTTPS origin. Check revision `0008` with `python -m alembic current` from a private terminal connected to the same database. Confirm `/auth/status` includes `demoConfigured: true`.
5. In a fresh private browser session, sign in with `demo@rescuemesh.example` or `rescuemesh_demo`. Confirm `/v1/operators/me` reports `identity: "demo"` and `role: "viewer"`. Verify that the dashboard labels its SOS and device records as synthetic and that each fixture SOS points to a device returned by `/v1/demo/devices`. Using the same session, verify that standard incident list, summary and detail reads are denied. Check incident status and device enrollment or token authorization against disposable staging with synthetic identifiers if exercising rejection on mutating routes. Sign out and confirm the demo projections require authentication again. Keep cookies, CSRF tokens and login payloads out of recorded evidence.

## Roll out reviewer self-registration

1. Confirm the Render service targets the intended Neon database. Set `RESCUEMESH_MIGRATE_ON_START=true` and `RESCUEMESH_DEMO_REGISTRATION_ENABLED=true` in Render. The reviewer flow uses migration `0008`, which also provides the credential storage for the shared demo.
2. For reviewer-only access, set `RESCUEMESH_DEMO_ENABLED=false`. This lets the service start if a previous rollout left that flag enabled with an empty `RESCUEMESH_DEMO_PASSWORD`. To offer both access methods, enable the shared demo separately and follow its password and provisioning steps above.
3. Deploy the approved revision and confirm `/health/live` and `/health/ready` return HTTP 200. From a private terminal connected to the same database, confirm `python -m alembic current` reports `0008`. Confirm `/auth/status` reports `demoRegistrationEnabled: true` and, for a reviewer-only rollout, omits `demoConfigured`.
4. In a fresh private browser session, use **Register as a reviewer** with a synthetic email address and a unique password. Confirm the session opens the synthetic SOS and device views and `/v1/operators/me` reports `identity: "demo"` and `role: "viewer"`. Sign out, sign back in with the same credentials, and confirm ordinary incident reads remain denied. Exercise rejection of live-data mutations against disposable staging with synthetic identifiers. Keep credentials and session tokens out of validation records.
5. To disable reviewer registration and reviewer sign-in, set `RESCUEMESH_DEMO_REGISTRATION_ENABLED=false` and redeploy. Confirm `/auth/status` omits `demoRegistrationEnabled` and a previously signed-in reviewer can no longer access demo projections. Existing reviewer records remain in PostgreSQL.

## Competition checklist

- Confirm both dashboards still show Free and the backend is at migration `0008`.
- Open readiness and Swagger on the demo network. Confirm automatic enrollment is open and pre-enroll phones while online.
- Use synthetic SOS details. Verify offline queueing after restart and demonstrate the independent two-phone drill.
- Verify duplicate API submissions, operator acknowledgement, and origin status when those live integrations have been exercised.
- Record the exact build, verified HTTPS origin, and which parts of the flow were exercised live.
