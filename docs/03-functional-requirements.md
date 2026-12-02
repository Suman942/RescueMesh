# Functional requirements

P0 is required for the competition MVP. P1 is stretch scope. Acceptance checks use enrolled exercise devices and synthetic data.

## Android application

- **AND-01 · Enroll device · P0.** Enroll with an unexpired invitation, persist identity and reopen onboarding after revocation or credential expiry.

- **AND-02 · Start and stop mesh · P0.** An explicit start enables discovery and a visible session; stop closes every peer and stops advertising.

- **AND-03 · Discover nearby peers · P0.** Show eligible discoveries and update the list when a peer departs.

- **AND-04 · Manage connected peers · P0.** Show authenticated peers and allow a user to disconnect one without stopping the session.

- **AND-05 · Send offline peer text · P1.** An authenticated direct peer receives bounded text with both phones offline; direct text stays out of gateway sync.

- **AND-06 · Create SOS · P0.** Save an SOS and its SDK message atomically without internet.

- **AND-07 · Attach GPS fix · P0.** Attach a timestamped offline fix when available; continue after denial or timeout.

- **AND-08 · Select emergency category · P0.** Offer medical, evacuation, supplies and other; reject unknown values at the domain boundary.

- **AND-09 · View incident history · P0.** Prior SOS and evidence remain visible after app restart.

- **AND-10 · Show delivery evidence · P0.** Peer ACK, server acceptance and operator acknowledgement have separate labels.

- **AND-11 · Forward emergency traffic · P0.** Relay an eligible opaque envelope while a mesh session is active.

- **AND-12 · Synchronize as gateway · P0.** Schedule a bounded upload when validated connectivity appears and retry transient failures.

- **AND-13 · Handle permissions · P0.** Explain missing permissions and recover after the user restores them.

- **AND-14 · Monitor connectivity · P0.** Changing connectivity updates UI and schedules sync without duplicating a running job.

## Mesh SDK

- **SDK-01 · Advertise and discover · P0.** Two supported phones discover each other through the same Nearby service ID.

- **SDK-02 · Manage connection lifecycle · P0.** Authenticate within a timeout and expose connect/disconnect events for one logical peer session.

- **SDK-03 · Encode and decode frames · P0.** Round-trip known fixtures and reject oversized or unsupported frames.

- **SDK-04 · Forward multiple hops · P0.** A reaches C through B while A–C sessions are disallowed.

- **SDK-05 · Controlled flooding · P0.** A new eligible peer receives one durable copy per message under repeated connections.

- **SDK-06 · Assign message identity · P0.** Create a UUIDv4 once per message and reuse it for every retry.

- **SDK-07 · Suppress duplicates · P0.** An identical UUID and digest receives a refreshed ACK with no duplicate row.

- **SDK-08 · Prevent loops · P0.** A ring terminates after bounded retries even when every radio link is bidirectional.

- **SDK-09 · Enforce hop budget · P0.** A message at the signed limit can upload and cannot relay again.

- **SDK-10 · Enforce expiration · P0.** Expired payloads cannot enter send or upload queues.

- **SDK-11 · Persist across partitions · P0.** When C connects later, B forwards the pending message.

- **SDK-12 · Persist outgoing work · P0.** Queued sends and claims survive process death and recover after lease expiry.

- **SDK-13 · Retry with backoff · P0.** A missing ACK retries with jitter within the signed expiry and per-peer budget.

- **SDK-14 · Confirm peer receipt · P0.** Peer ACK is emitted only after recipient commit or an identical already-committed copy.

- **SDK-15 · Propagate server receipt · P0.** A signed receipt returns over later contacts and stops relay work for that digest.

- **SDK-16 · Prioritize outgoing work · P0.** Urgent items take precedence while a configured burst limit lets normal work proceed.

- **SDK-17 · Recover on restart · P0.** Reload durable state and resume pending work after explicit session activation.

- **SDK-18 · Abstract transport · P0.** Run identical forwarding tests over fake and Nearby adapters.

- **SDK-19 · Expose event streams · P0.** Observers see current connected peers and committed evidence state without polling Room directly.

## Backend

- **API-01 · Register and authenticate device · P0.** A single-use invitation and proof of possession yield a certificate; revoked credentials cannot obtain tokens.

- **API-02 · Ingest secure SOS · P0.** Accept valid origin signature and authenticated gateway; reject tampered data.

- **API-03 · Accept batches · P0.** Return one item outcome per submitted envelope and commit independent valid items.

- **API-04 · Process idempotently · P0.** Concurrent retries return the same logical receipt for one accepted digest.

- **API-05 · Prevent duplicate emergencies · P0.** Same UUID and different digest returns conflict; concurrent gateways create one incident.

- **API-06 · Retrieve emergency records · P0.** Authorized readers can retrieve incident details and status history.

- **API-07 · Update incident status · P0.** Authorized writers make allowed transitions with version checking and audit.

- **API-08 · Authenticate rescue operators · P0.** Use OIDC and reject expired sessions.

- **API-09 · Enforce roles · P0.** Viewer cannot mutate incident status; admin enrollment rights are enforced independently.

- **API-10 · Query incidents by location · P0.** Bounding box and cursor queries return only in-scope rows and stable page order.

- **API-11 · Refresh dashboard data · P0.** Conditional REST polling observes a committed incident and returns 304 on unchanged representations.

- **API-12 · Rate-limit abuse · P0.** Exceeding gateway budget returns 429 with Retry-After.

- **API-13 · Record audit metadata · P0.** Log actor, action, target, timestamp and outcome for security and status changes.

- **API-14 · Report service health · P0.** Liveness stays 200 during DB outage; readiness returns 503.

## Web dashboard

- **WEB-01 · Login as operator · P0.** Authenticated, authorized accounts can open the console; expired sessions return to login.

- **WEB-02 · Show overview · P0.** Show counts by status for the active filters.

- **WEB-03 · Show incident map · P0.** Valid locations have markers; missing coordinates remain visible in the list.

- **WEB-04 · List incidents · P0.** Render cursor pages and retain filters during refresh.

- **WEB-05 · Filter by category · P0.** Changing category resets pagination and updates map and list.

- **WEB-06 · Filter by priority · P0.** Selecting priority synchronizes list, map and counts.

- **WEB-07 · Inspect incident details · P0.** Open a detail view with category, note, status and timeline.

- **WEB-08 · Show location and time · P0.** Display received and origin times plus accuracy when available.

- **WEB-09 · Show relay metadata · P0.** Display gateway-reported hops with an unverified label.

- **WEB-10 · Manage rescue status · P0.** Authorized operators acknowledge and update status, with conflict recovery.

- **WEB-11 · Notify on new requests · P0.** New incidents trigger one accessible notice after the initial poll.
