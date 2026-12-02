# Testing strategy

- **Protocol unit tests.** Shared fixtures for canonical signatures, certificates, expired envelopes, receipt tombstones, UUID conflicts, invalid versions, bounded parsing, retry fairness and hop limits. Use fake transport, clocks and seeded randomness.
- **Distributed integration.** Simulate A–B–C, rings, partitions, concurrent sends and simultaneous gateway uploads. Verify every committed transition, retention cleanup and stable receipts after a lost HTTP response.
- **Android.** Test Room migration and process kill between insert and ACK, permission denial, GPS timeout, restart, network changes and battery use. Use at least three physical phones and explicitly block A–C pairing in the demo harness. Confirm topology from connection logs.
- **Backend.** Pytest with real PostgreSQL covers invite reuse, wrong realm, invalid signatures, token expiry, rate limits, partial batches, concurrent upserts, stable pagination, optimistic status updates and migration replay.
- **Dashboard.** Exercise login expiry, route navigation, map failure, empty filters, stale polling, duplicate notifications, version conflict and keyboard screen-reader workflows.
- **End to end.** Record device models and builds, response traces with synthetic IDs, acceptance timestamps, final incident row count and both visible delivery milestones. Run at least 20 controlled multi-hop trials before asserting reliability targets.
- **Security and privacy.** Test mutated ciphertext, signed header changes, unauthorized reader/operator actions, replay, revocation and log redaction. Verify the plaintext SOS remains absent on relay-only phones.
