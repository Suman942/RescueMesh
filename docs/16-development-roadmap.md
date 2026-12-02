# Development roadmap

Plan for 24 development days at 3–4 hours per day (72–96 hours). Each phase ends with a check that makes it clear whether to move on. Use synthetic SOS data throughout. Line up three Android phones with Google Play services, a staging URL and an operator test account on day 1.

Follow the [mesh SDK](#mesh-sdk), [backend](#backend), [mobile frontend](#mobile-frontend-android), and [integration and demo](#integration-and-demo) tracks. Day numbers refer to the same project calendar. Where two tracks share a day, split that day's effort between them.

## Mesh SDK

### Offline transport · Days 1–3

1. **Day 1 · Android setup and permissions.** Scaffold the app and SDK modules, install the debug build on A and B, and expose session and permission state. **Done when** both phones launch and the app explains how to recover from a denied permission.
2. **Day 2 · Discover and connect.** Add Nearby advertising, discovery and connection callbacks. **Done when** A and B connect, disconnect and reconnect with internet off and peer radios enabled.
3. **Day 3 · Exchange offline data.** Add the byte-payload path and capture device and radio settings. **Done when** A and B exchange bytes in both directions without internet. This is the first mandatory physical-device checkpoint.

### Multi-hop relay · Days 4–7

4. **Day 4 · Define the envelope.** Add a version, message ID, priority, expiry and hop budget. **Done when** fixtures round-trip and malformed or unsupported frames are rejected.
5. **Day 5 · Forward through one relay.** Implement controlled forwarding and restrict test connections to A–B and B–C. **Done when** C receives A’s message via B and connection logs show no direct A–C session.
6. **Day 6 · Stop loops and duplicates.** Add ID and digest checks, a hop limit and expiry enforcement. **Done when** replay and ring tests produce one accepted copy at each device and forwarding terminates.
7. **Day 7 · Repeat on phones.** Run three physical A–B–C trials. **Done when** all three succeed. If they fail, isolate simultaneous versus delayed contact and record which topology reliably works before expanding scope.

### Durable relay · Days 8–11

8. **Day 8 · Persist messages.** Add Room records for messages and pending work. **Done when** an accepted message is still present after app restart.
9. **Day 9 · Acknowledge durable receipt.** Send peer ACK only after commit and match it to outstanding work. **Done when** an interrupted write generates no ACK and an identical committed replay can be acknowledged.
10. **Day 10 · Recover pending forwarding.** Add leases, bounded retries and expiry. **Done when** an abandoned lease recovers and an expired message is never resent.
11. **Day 11 · Prove delayed delivery.** Kill B after it stores A’s message, then restart B’s session before introducing C. **Done when** C receives the stored SOS fixture and returns a peer ACK.

## Backend

Use the [OpenAPI contract](api/openapi.yaml) and signed SOS fixtures to test the API before connecting the mobile app.

- **B1 · Day 15 · Start the API and database.** Set up FastAPI, PostgreSQL, Alembic, and health checks. **Done when** the initial migration runs and readiness reports a database outage.
- **B2 · Day 15 · Enroll and authenticate devices.** Add invitation, challenge, and token endpoints. **Depends on** B1. **Done when** a staging device enrolls over HTTPS and reused enrollment proofs are rejected.
- **B3 · Day 16 · Ingest and deduplicate SOS messages.** Verify signed envelopes, support batch outcomes, and issue signed receipts after commit. **Depends on** B2. **Done when** two gateways submitting the same envelope create one incident and receive the same logical receipt.
- **B4 · Day 18 · Secure operator access.** Wire OIDC, session checks, roles, and realm scope. **Done when** a valid operator session works and a cross-realm request is rejected.
- **B5 · Day 19 · Serve incident queries.** Add incident details, list filters, map bounds, summary counts, and conditional responses. **Depends on** B3 and B4. **Done when** seeded incidents produce correct filtered results and an unchanged query returns 304.
- **B6 · Day 20 · Write incident status.** Validate allowed transitions and expected versions, then commit status history and audit metadata. **Depends on** B4. **Done when** the API accepts an authorized transition, rejects a viewer’s write, and returns a conflict for a stale version.

## Mobile frontend (Android)

Build the participant app with Kotlin, Jetpack Compose and Material 3. Use SDK fixtures for screen development and OpenAPI fixtures until staging is ready.

- **M1 · Day 12 · Build SOS and history.** Add category, note and submission controls. **Depends on** the SDK submission interface. **Done when** an offline SOS queues and remains visible after restart.
- **M2 · Day 13 · Attach optional GPS.** Include coordinates, accuracy and capture time when available. **Done when** a denied permission or missing fix still allows submission.
- **M3 · Day 14 · Add mesh session controls.** Show connected peers and session state, and integrate encrypted SOS payloads using exercise credentials. **Done when** a participant can start and stop the session and an authenticated relay forwards the payload without reading it.
- **M4 · Day 17 · Enroll and sync.** Connect device enrollment and the outbox to staging. **Depends on** B2 and B3. **Done when** C uploads after reconnecting, safely retries a lost response and can relay a valid receipt back to A when a return path appears.
- **M5 · Day 18 · Show delivery evidence.** Give local queueing, peer receipt and server acceptance separate labels. **Done when** a peer ACK updates only peer receipt and verified server evidence updates server acceptance.
- **M6 · Day 19 · Polish recovery and accessibility.** Cover permission denial, disconnects and pending uploads. **Done when** a participant can complete an offline SOS with TalkBack and understand how to recover from each failure.
- **M7 · Day 20 · Show operator acknowledgement.** Refresh the sender's incident status when internet returns. **Depends on** B6 and the origin status endpoint. **Done when** acknowledgement appears after server confirmation and a failed refresh preserves the last known status.

The web operator dashboard is a follow-on client. The mobile MVP uses an authenticated API client to demonstrate operator acknowledgement.

## Integration and demo

- **Day 21 · Test physical-device failures.** Exercise permission denial, disconnects, restart and failed uploads on the reference phones. **Done when** each result is recorded with device model and build.
- **Day 22 · Test security and privacy.** Run tamper, replay, revocation, cross-realm and log-redaction checks. **Done when** every failed check has a fix or a documented limitation before rehearsal.
- **Day 23 · Rehearse and record.** Run the complete delayed relay and gateway upload with synthetic data. **Done when** the staging API shows one incident, an operator acknowledges it, the Android app shows the acknowledgement, and a backup recording captures the run.
- **Day 24 · Buffer and submission.** Fix demo-blocking regressions, verify setup instructions, and assemble the architecture summary and evidence of Codex use. **Done when** the submission package and backup demo are ready.

Transport, multi-hop and durable relay are the dependencies that drive the schedule. Prepare staging and operator access early so they are ready when gateway and operator API work begins. Direct peer chat, advanced background behavior and the web operator dashboard follow the end-to-end MVP gate.
