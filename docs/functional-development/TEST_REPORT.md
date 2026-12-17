# Test report

Final automated test totals were 70 passed, zero failed, and zero skipped. The backend suite passed 33 tests against disposable PostgreSQL and emitted one existing Starlette TestClient deprecation warning. Android passed 37 JVM tests, with 31 in app and six in mesh. Android lint and debug APK assembly passed. A SQLite migration smoke verified the default on an existing row and the exported Room schema. Dashboard TypeScript and Vite production build passed.

## Functional acceptance

| Task | Implementation Status | Verification Status | Evidence |
| --- | --- | --- | --- |
| Mobile drill dashboard visibility | COMPLETED | PARTIALLY COMPLETED | Signed local fixture synced, appeared with a Drill label, and remained one record on replay. Physical Android offline sync was blocked. |
| Real device and SOS integration | COMPLETED | COMPLETED | Local administrator workspace displayed enrolled device telemetry and persisted signed SOS backed by disposable PostgreSQL. |
| Reviewer simulated acknowledgement | COMPLETED | COMPLETED | Chrome exercised the synthetic lifecycle and rejected production access. |
| Production admin acknowledgement | COMPLETED | COMPLETED | Local administrator acknowledged the persisted drill; the originating device retrieved its status. |
| Production admin resolution | COMPLETED | COMPLETED | Local Chrome verified direct resolution at version 3 and resolution through in-progress at version 4. The version 3 state persisted across a Uvicorn restart. |
| Security verification | COMPLETED | COMPLETED | Architect review and tests covered role and realm restrictions, reviewer denial, CSRF, row lock, version checks and audit. |
| Regression testing | COMPLETED | COMPLETED | Backend and Android suites, dashboard build, and local browser smoke passed. |

The administrator flows ran locally with real database-backed routes and synthetic records. They did not run against live production data. ADB reported one unauthorized handset. Physical verification remains blocked on USB debugging authorization and a trusted, reachable isolated HTTPS enrollment target. The handset's current profile targets Render, and production testing was outside this run.

## Commands and evidence

- Backend: `python -m pytest -q` against disposable PostgreSQL. The summary was `33 passed, 1 warning`. Log: `functional-backend.txt`.
- Android Gradle unit tests, lint and debug APK assembly. Final unit count: `37 passed`. The APK was generated in `android/app/build/outputs/apk/debug/`.
- Dashboard: `npm run build`. Log: `functional-build.txt`.
- Local Chrome smoke: `functional-browser.txt` and `functional-direct-browser.txt`. The second run reported `PASS originating device API returned the dashboard resolution after a backend process restart`.

## Screenshots

The screenshots show disposable local test data. The filenames are `rescuemesh-functional-local-drill-directly-resolved.png`, `rescuemesh-functional-local-drill-resolved.png`, and `rescuemesh-functional-local-device-telemetry.png`.
