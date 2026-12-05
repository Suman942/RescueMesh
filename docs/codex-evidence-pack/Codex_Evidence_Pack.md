# RescueMesh · Codex Evidence Pack of Stages and Models Used

5 December 2026 · GeeksforGeeks × OpenAI Build with Codex

## Executive summary

RescueMesh demonstrates an offline-first workflow for carrying synthetic SOS requests from an Android participant to a realm-scoped operator workspace. The reviewed checkout is 7f62b6236829. This pack indexes 74 items and documents implementation, historical Codex use and current verification gaps.

Core stack: Kotlin and Compose, Room, WorkManager, Google Nearby Connections, FastAPI, SQLAlchemy, Psycopg, PostgreSQL, Alembic, React, TypeScript, Vite, Docker, Render and Neon.

The audit dashboard build passed. Backend pytest reported 1 pass and 20 skips. Existing Android reports were available, while a fresh Android run was blocked. Current hosted health and operator acknowledgement remain unverified. Evidence [E001](EVIDENCE_INDEX.md#e001), [E002](EVIDENCE_INDEX.md#e002), [E003](EVIDENCE_INDEX.md#e003), [E046](EVIDENCE_INDEX.md#e046), [E047](EVIDENCE_INDEX.md#e047), [E048](EVIDENCE_INDEX.md#e048), [E049](EVIDENCE_INDEX.md#e049), [E050](EVIDENCE_INDEX.md#e050), [E051](EVIDENCE_INDEX.md#e051).



## Stage 1 · Problem identification and planning

RescueMesh is an offline-first emergency communication prototype. When internet access fails, nearby Android devices can exchange a signed encrypted SOS envelope. An enrolled origin or a relay that later gains internet connectivity can upload the envelope to a shared API. Operators review and update synthetic incidents within an exercise realm.

The objectives are restart durability, useful progress through intermittent nearby contact, integrity and confidentiality, bounded forwarding, duplicate suppression and distinct delivery states. The repository roadmap divides FastAPI, Android, mesh SDK, operator web and validation work. Its checkpoint plans 24 development days at 3–4 hours per day. Git dates describe the observed implementation window.

- [Problem statement](../../docs/02-problem-statement.md)
- [Functional requirements](../../docs/03-functional-requirements.md)
- [Non-functional requirements](../../docs/04-non-functional-requirements.md)
- [Development roadmap](../../docs/16-development-roadmap.md)
- [Competition demo plan](../../docs/18-competition-demo-plan.md)

Evidence [E001](EVIDENCE_INDEX.md#e001), [E003](EVIDENCE_INDEX.md#e003), [E029](EVIDENCE_INDEX.md#e029), [E005](EVIDENCE_INDEX.md#e005).

Codex helped break the work into phases and distinguish Android and backend tracks. Evidence [E030](EVIDENCE_INDEX.md#e030).



## Stage 2 · System architecture and design

- **Android participant app.** Kotlin, Compose and Material 3. MainActivity and RescueScreen use ViewModels and a Room-backed repository. RescueDatabase and checked-in schemas preserve versions 1–8. RescueViewModel handles review/confirmation and optional GPS.
- **Enrollment.** DeviceEnrollment, EnrollmentViewModel and DeviceProof coordinate invitation/challenge, device-key signature, device certificate and short-lived access token. Staging can self-enroll against its configured realm and supports resetting local enrollment.
- **Offline mesh.** NearbyMeshTransport implements foreground P2P_CLUSTER discovery, pairing-code confirmation and bytes. MeshEnvelopeCodec encodes versioned frames. QueuedSosRelay verifies prepared trust material, signed nonces and link binding. The relay persists the original envelope before peer acknowledgement.
- **Online path.** StagingUploadWorker schedules network-constrained upload with WorkManager. StagingUploader reuses the original envelope and message ID. FastAPI validates origin and gateway, decrypts the payload and persists a stable receipt. OriginStatusViewModel retrieves server and operator status.
- **Backend.** FastAPI/Pydantic, SQLAlchemy/Psycopg and Alembic. Relevant modules under backend/rescuemesh are device_auth.py, device_credentials.py, sos.py, incident_queries.py, local_admin.py and operator_auth.py. PostgreSQL stores devices, invites, challenges, incidents, gateway records, status histories, operator sessions and audit records. Alembic revisions 0001–0007 track the schema.
- **Dashboard.** React, TypeScript and Vite. dashboard_web/src/api.ts talks to same-origin operator and incident routes. main.tsx presents list, filters, details and status actions. FastAPI serves the built site. Realm restrictions, role checks, CSRF and optimistic status versioning govern writes.
- **Decisions.** [ADRs](../../docs/adr/README.md) document controlled flooding as a routing design, modular backend, durable evidence and security. [API contract](../../docs/api/openapi.yaml) and [queued SOS design](../../docs/19-queued-sos-relay.md) describe the integration. Delayed three-device forwarding remains a validation gap.


Codex discussed phasing and enrollment design. Evidence [E002](EVIDENCE_INDEX.md#e002), [E031](EVIDENCE_INDEX.md#e031), [E040](EVIDENCE_INDEX.md#e040).

![System](diagrams/01-system.png)
![Sos flow](diagrams/02-sos-flow.png)
![Security](diagrams/16-security.png)

## Stage 3 · Implementation

- **2 December 2026.** Initial architecture, signed enrollment, ingest, realm-scoped operator queries, Android prototype, Room history and optional GPS. Evidence [E005](EVIDENCE_INDEX.md#e005), [E006](EVIDENCE_INDEX.md#e006), [E007](EVIDENCE_INDEX.md#e007), [E008](EVIDENCE_INDEX.md#e008), [E009](EVIDENCE_INDEX.md#e009), [E012](EVIDENCE_INDEX.md#e012), [E013](EVIDENCE_INDEX.md#e013).
- **3 December 2026.** Drill correction, Render/Neon configuration, TLS trust fix, reconnect upload and authenticated first-hop queued relay. Evidence [E014](EVIDENCE_INDEX.md#e014), [E016](EVIDENCE_INDEX.md#e016), [E017](EVIDENCE_INDEX.md#e017), [E018](EVIDENCE_INDEX.md#e018), [E019](EVIDENCE_INDEX.md#e019).
- **4 December 2026.** Receiver history, self-enrollment and reset, operator dashboard, acknowledgement workflow and local admin provisioning. Evidence [E020](EVIDENCE_INDEX.md#e020), [E021](EVIDENCE_INDEX.md#e021), [E022](EVIDENCE_INDEX.md#e022), [E023](EVIDENCE_INDEX.md#e023), [E025](EVIDENCE_INDEX.md#e025), [E026](EVIDENCE_INDEX.md#e026), [E027](EVIDENCE_INDEX.md#e027), [E028](EVIDENCE_INDEX.md#e028).
- **5 December 2026.** Evidence collection and fresh local checks. Evidence [E046](EVIDENCE_INDEX.md#e046), [E047](EVIDENCE_INDEX.md#e047), [E048](EVIDENCE_INDEX.md#e048), [E049](EVIDENCE_INDEX.md#e049), [E050](EVIDENCE_INDEX.md#e050), [E051](EVIDENCE_INDEX.md#e051).

See [full Git commit history](GIT_COMMIT_HISTORY.md).

Integration sequence: enrolled Android device creates an envelope; origin or authenticated peer uploads after reconnect; backend persists an incident and receipt; dashboard filters incidents by realm; status write is visible through the device origin status endpoint. Sources and tests are indexed separately. Codex records cover relay implementation and dashboard phases. Evidence [E074](EVIDENCE_INDEX.md#e074), [E033](EVIDENCE_INDEX.md#e033), [E037](EVIDENCE_INDEX.md#e037), [E041](EVIDENCE_INDEX.md#e041), [E044](EVIDENCE_INDEX.md#e044).



## Stage 4 · Debugging and problem solving

The historical drill was reported with the wrong category. The repair in b6bfb57 updated the practice transfer and participant controls, with related Android test and walkthrough evidence. The historical response attributes the mismatch to a fixed Medical practice payload and describes transferring the chosen category after the fix. Evidence [E014](EVIDENCE_INDEX.md#e014), [E035](EVIDENCE_INDEX.md#e035).

A phone reported “Advertising failed,” and a later relay session reported “Transport did not complete the send.” The transcript records troubleshooting. A device-specific root cause and controlled before/after reproduction are unavailable for these messages. Evidence [E034](EVIDENCE_INDEX.md#e034), [E035](EVIDENCE_INDEX.md#e035), [E038](EVIDENCE_INDEX.md#e038).

TLS certificate verification failed from the Render container. Commit 25a5daf installs the CA bundle and points the bundled OpenSSL runtime at the Debian trust store. Historical readiness and Swagger HTTP 200 are recorded in the checkpoint. Current smoke checks are described in deployment. Evidence [E017](EVIDENCE_INDEX.md#e017), [E003](EVIDENCE_INDEX.md#e003), [E036](EVIDENCE_INDEX.md#e036), [E042](EVIDENCE_INDEX.md#e042).



## Stage 5 · Testing and validation

## Fresh checks · 5 December 2026

- **Backend pytest:** 1 passed, 20 skipped, 0 failed. Health coverage verified HTTP 200 liveness and HTTP 503 readiness during an induced database outage. Integration fixtures require RESCUEMESH_TEST_DATABASE_URL pointing to disposable PostgreSQL. The initial pytest command hit a cache path validation error. Running from backend with -p no:cacheprovider recovered execution. Evidence [E049](EVIDENCE_INDEX.md#e049), [E048](EVIDENCE_INDEX.md#e048).
- **Dashboard:** TypeScript and Vite production build passed. Evidence [E050](EVIDENCE_INDEX.md#e050).
- **Android:** A fresh build, unit run and lint could not be verified. The wrapper could not lock its user Gradle distribution. The isolated offline Gradle retry reached configuration, then failed to resolve Android Gradle Plugin 8.10.1. Existing output reports 31 Android tests across app and SDK, with zero failures, errors or skips. Cached app lint reports 0 errors and 14 warnings. Transport demo lint reports 0 errors and 4 warnings. The revision behind these artifacts is unverified. Evidence [E046](EVIDENCE_INDEX.md#e046), [E052](EVIDENCE_INDEX.md#e052), [E047](EVIDENCE_INDEX.md#e047).
- **Hosted HTTP:** Curl DNS resolution failed for liveness, readiness and Swagger. No HTTP response was observed. Evidence [E051](EVIDENCE_INDEX.md#e051).

## Historical check coverage

The checkpoint reports 16 and 17 backend passes at earlier milestones, Android build/unit/lint passes, a two-phone practice drill, receiver history persistence, physical-device staging enrollment, direct upload and automatic upload after reconnect. The practice drill and original signed SOS exercise are distinct. A later participant message reports a pass for the original-SOS exercise. Raw current-revision physical-device traces are unavailable. Evidence [E003](EVIDENCE_INDEX.md#e003), [E032](EVIDENCE_INDEX.md#e032), [E039](EVIDENCE_INDEX.md#e039).

Database-dependent tests cover enrollment, challenge replay and expiry, concurrent invitation use, SOS ingestion, gateway competition and receipt replay, OIDC and incident scope/status. Repeat with disposable PostgreSQL for a current result. A current physical-device run should trace one synthetic ID from offline queue through relay receipt, gateway upload, operator acknowledgement and origin refresh. Verify delayed three-phone forwarding in its own run.



## Stage 6 · Deployment

Render Free Docker blueprint, Virginia region. The root Docker context builds the operator web UI into the FastAPI image. Startup can apply Alembic migrations and provision the local administrator. Auto deploy is disabled in the checked-in blueprint. Neon PostgreSQL stores staging data. Evidence [E004](EVIDENCE_INDEX.md#e004), [E016](EVIDENCE_INDEX.md#e016), [E028](EVIDENCE_INDEX.md#e028).

The historical deployment reported “SSL error: certificate verify failed.” Commit 25a5daf installed Debian CA roots and configured OpenSSL trust paths. The runbook retains verify-full TLS. The checkpoint reports readiness and Swagger HTTP 200 and expected rejection of an invalid invitation. Fresh audit requests produced a DNS error, leaving current runtime status and deployed revision unknown. Evidence [E017](EVIDENCE_INDEX.md#e017), [E003](EVIDENCE_INDEX.md#e003), [E051](EVIDENCE_INDEX.md#e051), [E036](EVIDENCE_INDEX.md#e036), [E042](EVIDENCE_INDEX.md#e042).

- [GitHub repository](https://github.com/Suman942/RescueMesh)
- [Staging dashboard](https://rescuemesh-backend-lwri.onrender.com/)
- [Liveness](https://rescuemesh-backend-lwri.onrender.com/health/live)
- [Readiness](https://rescuemesh-backend-lwri.onrender.com/health/ready)
- [Swagger](https://rescuemesh-backend-lwri.onrender.com/docs)
- [Render blueprint](../../render.yaml)
- [Deployment runbook](../../docs/DEPLOYMENT.md)



![Deployment](diagrams/15-deployment.png)

## Stage 7 · Final product demonstration

The Android screenshots show test SOS review and the earlier enrollment flow. Any dashboard capture uses synthetic local API fixtures and establishes UI rendering only. The implementation includes one-tap staging enrollment, offline queueing, Nearby peer relay, reconnect upload, operator inventory and acknowledgement. Participant history distinguishes peer receipt, server acceptance and operator acknowledgement.

The original practice drill and physical queue/gateway reports are historical. Capture a fresh two-phone run through an authenticated operator acknowledgement before making an end-to-end claim about the audited revision. The delayed three-phone path and receipt propagation remain follow-up validation.

Codex assisted with demo flow and wiring the operator workspace toward live data. Evidence [E003](EVIDENCE_INDEX.md#e003), [E023](EVIDENCE_INDEX.md#e023), [E025](EVIDENCE_INDEX.md#e025), [E043](EVIDENCE_INDEX.md#e043), [E063](EVIDENCE_INDEX.md#e063), [E064](EVIDENCE_INDEX.md#e064), [E065](EVIDENCE_INDEX.md#e065).

![Android SOS review, historical emulator walkthrough at 00:16](screenshots/android-walkthrough.png)
![Manual enrollment setup, historical relay walkthrough at 00:15](screenshots/relay-walkthrough.png)
![Operator dashboard with synthetic local response fixtures](screenshots/dashboard.png)

## Codex prompts and models

Verified historical model identifier: gpt-6.2-sol. Recorded reasoning effort: low. The same pair appears in the selected turns across all seven stages. See the attached model matrix and turn-level provenance for exact dates, session IDs and log locations. Unattributed historical model use is Not available – manual verification required. Evidence [E045](EVIDENCE_INDEX.md#e045).



## Readiness and conclusion

1. **Official form.** Open the GeeksforGeeks participant invitation or portal. Verify the exact submission fields, deadline and time zone, video and file limits, repository access, and what Codex evidence the form accepts. The public organizer page describes building and deploying a real project, submitting it, and leaving with a live repository. The pack provides the repo link and deployment configuration. Present operation and the private form’s detailed criteria remain unverified. Evidence [E073](EVIDENCE_INDEX.md#e073).
2. **Current staging.** Capture Render’s deployed SHA, deploy and migration status, and HTTP responses for liveness, readiness and Swagger from a reachable network. Confirm Neon migration state. Keep account details and database contents out of captures. Evidence [E051](EVIDENCE_INDEX.md#e051).
3. **End-to-end synthetic demo.** Enroll two physical phones. Record one SOS ID from offline A through B’s saved queue, B reconnecting and uploading, operator acknowledgement and A retrieving the updated state. Capture device and APK versions and the backend SHA. Test delayed A–B–C separately.
4. **Fresh test proof.** Use disposable PostgreSQL and a writable Android SDK and Gradle cache. Save database suite results, Android JUnit/lint and APK build output with the audited SHA. Evidence [E052](EVIDENCE_INDEX.md#e052).
5. **Unattributed work.** Verify any additional historical model or effort against the actual build turn. **Not available – manual verification required** where metadata is missing.
6. **Historical credential.** A source conversation contains a database credential that was excluded. Confirm rotation before sharing any source conversation. Share reviewed excerpts only.

The repository and verified Codex excerpts support the development narrative. Final evidence for current hosted operation and the official submission requirements remains outstanding.

See the companion Evidence Index for the full item catalog and all commit URLs. Evidence [E073](EVIDENCE_INDEX.md#e073).



## Companion evidence

- [Model matrix](MODELS_USED.md)
- [Historical prompts and responses](PROMPT_HISTORY.md)
- [Evidence index](EVIDENCE_INDEX.md)
- [Submission checklist](SUBMISSION_CHECKLIST.md)
