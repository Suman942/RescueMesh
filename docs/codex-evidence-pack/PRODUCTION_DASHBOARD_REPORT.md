# Production dashboard evidence

The candidate is based on `132857c0448ef2d826437629b2875a44048e1658`, the locally recorded `origin/main` revision before this change. Implementation used the isolated `codex/production-dashboard` worktree. The primary checkout contains separate dashboard, demo, and workflow drafts.

## Architecture and access

The React dashboard calls the same-origin FastAPI endpoints through the existing operator session cookie. Incident lists, counts, detail, relay history, and status changes use the real PostgreSQL records for the authenticated realm. State changes use the existing CSRF token and expected record version.

`GET /v1/devices/overview` is scoped to the administrator's realm. It reports total, active, and inactive enrollments and returns up to 100 recent enrollments. An active enrollment has an unexpired certificate and has not been revoked. Last seen and hop count come from the most recent tracked gateway relay. Missing last-seen, hop, or sync observations are shown as unknown. These fields do not measure current device connectivity.

Migration `0009` adds a per-device `device_sync_activity` row. The backend records the last measured sync when a gateway batch accepts at least one envelope. A timestamp is not manufactured for activity before this measurement was added. Reviewer sessions remain limited to the synthetic demo endpoints. The production workspace and its incident list, summary, detail, status update, and device overview endpoints require an administrator session. The administrator sees data for their own realm. Android origin-device status uses its existing device authentication path.

The dashboard polls active views every 25 seconds. It stops interval requests while the tab is hidden, refreshes on return, backs off after transient errors, and clears access-denied snapshots. A stale view shows the last successful refresh time.

## Change inventory

- Backend routing and data access: `backend/rescuemesh/{device_overview,incident_queries,main,models,operator_auth,sos}.py` and `backend/migrations/versions/0009_device_sync_activity.py`.
- Dashboard: `dashboard_web/src/{api,incidents,liveData}.ts`, `dashboard_web/src/{main,production}.tsx`, `dashboard_web/src/styles.css`, and `dashboard_web/README.md`.
- API and validation: `docs/api/openapi.yaml` and `backend/tests/{test_demo_account,test_device_auth,test_operator_auth,test_reviewer_registration}.py`.

## Validation and release

- Dashboard production build passed. The initial focused backend run passed 18 tests on disposable PostgreSQL.
- The first full backend run reported 28 passed and one failure because the existing demo test pinned the previous schema revision. The test now checks that the database is at the current Alembic head. The rerun passed all 29 backend tests and all 19 focused tests. Each run reported one Starlette TestClient deprecation warning. Git whitespace checks passed.
- Android compile and lint passed. All 31 Android JVM unit tests passed, with 25 app tests and 6 mesh tests. ADB listed zero devices, so the physical-device acceptance test was unavailable.
- Local Chrome exercised the full stack against disposable PostgreSQL using two enrolled fixture devices. The production queue started empty. A signed synthetic SOS reached the backend and appeared on an automatic refresh. A dashboard acknowledgement reached the authenticated origin-device API as version 2. Reviewer access to the production API returned HTTP 403, and logout was verified.
- The acknowledgement and enrolled-device screenshots depict the local synthetic run. The filenames are `rescuemesh-local-synthetic-admin-acknowledgement.png` and `rescuemesh-local-synthetic-admin-devices.png`. They exclude production records and are stored outside the repository.

The disposable database was cleaned up and its PostgreSQL instance stopped. GitHub main was independently confirmed at the baseline SHA. Public Render liveness, readiness, and authentication status each returned HTTP 200 and authentication status reported reviewer registration enabled. The public demo status combines both demo modes. Shared login was disabled in the last authenticated console observation. Fresh authenticated console verification was unavailable. The last historically verified Render release was `132857c` on `main` with On Commit deployments and an existing Neon PostgreSQL database. No production data access, push, deployment, deletion, or production SOS occurred for this candidate. A production rollout awaits approval for the exact revision and target.

## Agent provenance

The primary coordinator `/root` classified the task as cross-stack production dashboard work, integrated specialist handovers, and maintained the release gate. The following native project roles executed. Runtime UUIDs, model, and reasoning effort are unknown for these executions.

- `/root/architect` (`rescuemesh-architect`) defined the shared production dashboard architecture and API contract.
- `/root/backend` (`rescuemesh-backend`) implemented database migration, device and incident APIs, and OpenAPI contract changes.
- `/root/dashboard` (`rescuemesh-dashboard`) implemented the production dashboard and dashboard API integration.
- `/root/android` (`rescuemesh-android`) traced Android compatibility and ran Android checks.
- `/root/debugger` (`rescuemesh-debugger`) handled two diagnostic handovers.
- `/root/deployment` (`rescuemesh-deployment`) reviewed deployment state initially and on recheck.
- `/root/validator` (`rescuemesh-validator`) ran backend, build, and browser verification, including test alignment with the migration.
- `/root/evidence` (`rescuemesh-evidence-auditor`) reviewed the baseline, implementation boundaries, and test evidence and authored this report.
