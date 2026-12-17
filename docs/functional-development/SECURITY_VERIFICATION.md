# Security verification

The kind marker is inside the authenticated encrypted SOS payload. Ingestion validates it against the supported emergency and drill values. Missing kind retains legacy behavior. The existing authenticated origin and realm determine incident ownership. Synchronization reuses the existing envelope identity and replay handling.

Production incident and device APIs require an administrator session and scope access by realm. Production status changes retain CSRF checks, expected versions, and existing audit history. Reviewer simulation uses session-bound synthetic overlays and independent endpoints. The architect independently reviewed role and realm gates, CSRF, row locking, expected versions, identity audit fields, signed drill payloads, and reviewer separation. Runtime results are tracked in [TEST_REPORT.md](TEST_REPORT.md).
