# Manual test guide

Use disposable test data or a clearly identified drill in an approved environment.

1. Enroll a test Android device in the administrator's realm. Disable connectivity, create a mobile drill in the SOS form, and verify it appears in local History and the queue.
2. Restore connectivity while the queued envelope and enrollment are still usable. A drill saved without a usable enrollment remains local. After renewal, save a new drill for upload. Wait for synchronization and dashboard refresh. Confirm the incident appears once with the Drill label. Retrying the same sealed event should preserve one incident.
3. Sign in as a same-realm administrator. Open the drill, acknowledge it, resolve it, and verify status, action times and audit history after refresh. Repeat the read after a backend restart where available.
4. Sign in as a reviewer in a separate browser context. Acknowledge a synthetic SOS and refresh. Verify another reviewer retains independent state. Verify reviewer credentials cannot read or modify production incidents. Sign out and confirm protected demo access is revoked.
5. Check loading, empty and connection error states and confirm dashboard recovery when connectivity returns.
