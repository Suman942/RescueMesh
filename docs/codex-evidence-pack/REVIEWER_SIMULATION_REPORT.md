# Reviewer SOS simulation evidence

The isolated `codex/reviewer-simulation` worktree starts at `9230f12a7fda4441c1b9224eeb1691bf8a3d66bf`, the production administrator dashboard release. The reviewer simulation candidate builds on that revision.

## Architecture and data flow

The reviewer dashboard presents the synthetic SOS list, details, lifecycle badges, activity timeline, and acknowledgement and resolution timestamps. Reviewers confirm each transition and can reset the demonstration from the dashboard. The synthetic fixtures provide the baseline for each projection. The timeline labels the first entry as the initial state and shows when the synthetic report was received. Action timestamps are recorded only for actions performed in the session.

Migration `0010` adds `reviewer_demo_simulations` after `0009`. A row stores a version base and JSONB overlays keyed by the authenticated session's token digest. The API combines the fixtures with that session's events. Separate browser sessions receive independent state, and refreshing the current session preserves its changes. The API checks session ownership, revocation, and expiry while holding a session-row lock. Mutations serialize against logout and other writes. Logout and session replacement remove the corresponding overlay. Reset drops its events and advances the version base so a request issued before reset cannot update the reset SOS.

A session that expires without signing out loses access to its overlay. Its row can remain until its parent session row is removed, at which point the foreign key deletes the overlay. The simulation does not query or update production incident tables, trigger notifications or device commands, send mesh traffic, or enter production synchronization.

## API and access

| Method and route | Behavior |
| --- | --- |
| `GET /v1/demo/incidents` | Returns the session's synthetic projection, including status, version, timestamps, and history. |
| `PATCH /v1/demo/incidents/{incidentId}/status` | Accepts `status` and `expectedVersion` for the next allowed synthetic transition. |
| `POST /v1/demo/reset` | Clears the session's simulated events and returns the original samples. |

Status changes require an authenticated reviewer and CSRF token. The server validates the incident against the synthetic fixture IDs, enforces ordered transitions, and rejects stale duplicate requests without adding a second event. The UI calls the same-origin reviewer endpoints. Production incident routes retain the administrator-only boundary. The shared login remains disabled in the deployed configuration and does not need to be re-enabled for this feature.

## Change inventory

- Backend and schema: `backend/rescuemesh/{demo,operator_auth,operator_models}.py` and `backend/migrations/versions/0010_reviewer_demo_simulations.py`.
- Dashboard: `dashboard_web/src/{api.ts,demo.tsx,main.tsx,styles.css}`.
- Contract and tests: `docs/api/openapi.yaml` and `backend/tests/{test_demo_account,test_operator_auth,test_reviewer_registration}.py`.

## Validation and release

The final backend suite passed all 32 tests and the focused suite passed all 21 tests, with the existing Starlette TestClient deprecation warning. The temporary test database was removed. The dashboard production build and Git whitespace check passed. The final local browser smoke passed at desktop, tablet, and mobile widths of 1360, 820, and 390 pixels. Browser coverage included signup, confirmation and cancellation, acknowledgement, resolution, timeline, refresh persistence, reset, logout, re-login, and production API denial. At narrow widths the SOS table scrolls within its container. The two screenshots depict synthetic local data.

- Desktop: `rescuemesh-reviewer-simulation-local-desktop.png`
- Mobile: `rescuemesh-reviewer-simulation-local-mobile.png`

No push or production deployment was performed. Production approval applies to the exact candidate revision and target. The public reviewer workflow for this candidate remains unverified.

## Agent provenance

`/root` coordinated the cross-stack feature, integrated completed handovers, and tracked release approval. Native execution UUIDs, model, and reasoning effort are unknown.

- `/root/architect` (`rescuemesh-architect`) defined the session and API contract and independently reviewed authorization and isolation.
- `/root/backend` (`rescuemesh-backend`) implemented the reviewer APIs, overlay storage, session lifecycle behavior, and migration.
- `/root/dashboard` (`rescuemesh-dashboard`) built the simulation UI and same-origin API integration.
- `/root/deployment` (`rescuemesh-deployment`) reviewed the Render and Neon rollout.
- `/root/validator` (`rescuemesh-validator`) owned test changes and ran validation.
- `/root/evidence` (`rescuemesh-evidence-auditor`) audited the baseline and authored this report.
