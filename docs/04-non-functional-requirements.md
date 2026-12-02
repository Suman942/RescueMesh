# Non-functional requirements

All figures are proposed engineering targets. No benchmarks or field results have been recorded.

- **NFR-01 Reliability.** Deliver at least 19 of 20 valid SOS messages during a scripted A–B–C run with active links. Record time, device models and every failure.
- **NFR-02 Availability.** Target 99% backend readiness during a staffed 8-hour staging exercise, checked once per minute. Local creation remains available during server outage.
- **NFR-03 Performance.** Target p95 below 10 seconds from submission to durable receipt at C with both links established, and p95 API response below 500 ms for indexed incident listing under the staged workload.
- **NFR-04 Scalability.** Test 10,000 seeded incidents and 20 concurrent operators/gateways combined. Bound listing pages to 100 and sync batches to 25.
- **NFR-05 Security.** Reject all invalid-signature, expired-credential and forbidden-role cases in the acceptance suite. Use TLS for every remote API call.
- **NFR-06 Privacy.** Zero SOS notes, exact coordinates or credentials in relay logs and application telemetry. Verify with captured logs and API traces.
- **NFR-07 Fault tolerance.** Preserve every committed SOS across 20 relay-process restarts. A sender retries ambiguous receipts with the same ID.
- **NFR-08 Battery.** Measure an active, screen-off 60-minute mesh session against an idle control on each reference model. Target at most 10 percentage points of incremental drain.
- **NFR-09 Maintainability.** Android UI modules have no dependency on Nearby APIs. API schema and DB migrations pass CI on every change.
- **NFR-10 Testability.** Exercise every protocol acceptance and rejection class with an injected clock, fake transport and deterministic topology.
- **NFR-11 Accessibility.** Complete the SOS flow with TalkBack and the dashboard triage flow by keyboard. Verify focus order and WCAG 2.2 AA contrast on those flows.
- **NFR-12 Compatibility.** Proposed baseline Android 10 with Google Play services, verified on three phones spanning at least two manufacturers and two Android versions. Record unsupported combinations.
- **NFR-13 Offline operation.** Create, persist and relay SOS while all participants lack internet. Announce missing GPS in UI and allow manual note.
- **NFR-14 Partition recovery.** Deliver in at least 19 of 20 staged reconnect trials when a valid contact and retry opportunity occur before expiry.
- **NFR-15 Eventual consistency.** After C gains validated connectivity and an upload is accepted, target dashboard visibility within 15 seconds at the 5-second polling interval. Origin receipt still requires a return contact path.
- **NFR-16 Retention.** Remove expired relay payloads within 24 hours after the app next runs. Server purges closed incidents after 30 days and audit metadata after 90 days using a daily job. Apply the same 30-day maximum to backup snapshots.
