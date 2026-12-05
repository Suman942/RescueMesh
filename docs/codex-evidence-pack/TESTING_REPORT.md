# Testing report

## Fresh checks · 5 December 2026

- **Backend pytest:** 1 passed, 20 skipped, 0 failed. Health coverage verified HTTP 200 liveness and HTTP 503 readiness during an induced database outage. Integration fixtures require RESCUEMESH_TEST_DATABASE_URL pointing to disposable PostgreSQL. The initial pytest command hit a cache path validation error. Running from backend with -p no:cacheprovider recovered execution. Evidence [E049](EVIDENCE_INDEX.md#e049), [E048](EVIDENCE_INDEX.md#e048).
- **Dashboard:** TypeScript and Vite production build passed. Evidence [E050](EVIDENCE_INDEX.md#e050).
- **Android:** A fresh build, unit run and lint could not be verified. The wrapper could not lock its user Gradle distribution. The isolated offline Gradle retry reached configuration, then failed to resolve Android Gradle Plugin 8.10.1. Existing output reports 31 Android tests across app and SDK, with zero failures, errors or skips. Cached app lint reports 0 errors and 14 warnings. Transport demo lint reports 0 errors and 4 warnings. The revision behind these artifacts is unverified. Evidence [E046](EVIDENCE_INDEX.md#e046), [E052](EVIDENCE_INDEX.md#e052), [E047](EVIDENCE_INDEX.md#e047).
- **Hosted HTTP:** Curl DNS resolution failed for liveness, readiness and Swagger. No HTTP response was observed. Evidence [E051](EVIDENCE_INDEX.md#e051).

## Historical check coverage

The checkpoint reports 16 and 17 backend passes at earlier milestones, Android build/unit/lint passes, a two-phone practice drill, receiver history persistence, physical-device staging enrollment, direct upload and automatic upload after reconnect. The practice drill and original signed SOS exercise are distinct. A later participant message reports a pass for the original-SOS exercise. Raw current-revision physical-device traces are unavailable. Evidence [E003](EVIDENCE_INDEX.md#e003), [E032](EVIDENCE_INDEX.md#e032), [E039](EVIDENCE_INDEX.md#e039).

Database-dependent tests cover enrollment, challenge replay and expiry, concurrent invitation use, SOS ingestion, gateway competition and receipt replay, OIDC and incident scope/status. Repeat with disposable PostgreSQL for a current result. A current physical-device run should trace one synthetic ID from offline queue through relay receipt, gateway upload, operator acknowledgement and origin refresh. Verify delayed three-phone forwarding in its own run.
