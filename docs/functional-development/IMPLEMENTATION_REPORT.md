# Functional development implementation report

The isolated branch `codex/functional-development` starts at local administrator baseline `036456e`. The deployed revision was not independently verified for this task.

The Android SOS form can create an explicit mobile drill. It saves the drill indicator locally, seals and queues the authenticated envelope when enrollment is valid, and handles expired enrollment with a local-only save. Nearby practice fixtures stay in their existing exercise flow. The backend accepts an optional authenticated `kind` field, persists it, and exposes it through the existing incident responses. The administrator queue and detail show a Drill label. The reviewer simulator and administrator lifecycle continue to use their established routes and storage.

## Changed files

- Android UI and wiring: `MainActivity.kt`, `RescueMeshApplication.kt`, `RescueScreen.kt`, `RescueViewModel.kt`, and `strings.xml`.
- Android persistence and transport: `SosEnvelopeSealer.kt`, `SosRepository.kt`, `data/RescueDatabase.kt`, and `data/RoomSosRepository.kt`.
- Backend: `backend/rescuemesh/{incident_queries,sos,sos_models}.py` and `backend/migrations/versions/0012_incident_kind.py`.
- Dashboard and API contract: `dashboard_web/src/{api.ts,incidents.ts,production.tsx}` and `docs/api/openapi.yaml`.
- Tests: `android/app/src/test/java/org/rescuemesh/app/RescueViewModelTest.kt`, `android/app/src/test/java/org/rescuemesh/app/data/RoomSosRepositoryTest.kt`, and `backend/tests/test_device_auth.py`. Runtime results are recorded in [TEST_REPORT.md](TEST_REPORT.md).

## Release and rollback

Confirm the target revision and obtain explicit production approval. Deploy the approved revision with the existing Render and Neon configuration. Apply Alembic migration `0012` before serving the new backend. The migration adds a constrained incident kind and defaults historical records to emergency. The Android upgrade includes Room schema migration 8 to 9 and the exported schema file. This change introduces no environment variable.

Verify Render health and readiness, confirm the migrated database revision, and use only an explicitly identified drill for dashboard acceptance. Rollback requires approval. Revert the application revision first and keep the additive database column during recovery. Downgrading migration `0012` removes stored drill classification and requires a separate data-preservation decision. Coordinate any Android rollback with Room schema compatibility and preserve phone storage.

## Verification status

See [TEST_REPORT.md](TEST_REPORT.md) for current execution status and [CODEX_EVIDENCE_PACK.md](CODEX_EVIDENCE_PACK.md) for provenance.

Local database and browser verification passed. The candidate remains local and uncommitted in the evidence snapshot. Physical handset testing is blocked on USB debugging authorization and isolated HTTPS enrollment. Production rollout remains pending explicit approval.
