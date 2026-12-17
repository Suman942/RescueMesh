# Codex Evidence Pack

The primary coordinator is `/root`. The baseline is local commit `036456e` on isolated branch `codex/functional-development`. Exact runtime model metadata and native execution UUIDs remain unknown unless recorded by the coordinator.

- [Implementation and release](IMPLEMENTATION_REPORT.md)
- [Root causes and data flow](ROOT_CAUSE_ANALYSIS.md)
- [Validation matrix](TEST_REPORT.md)
- [Manual test guide](MANUAL_TEST_GUIDE.md)
- [Security verification](SECURITY_VERIFICATION.md)

## Native execution record

- `/root/architect` (`rescuemesh-architect`) traced the architecture, boundaries, and contracts.
- `/root/android` (`rescuemesh-android`) implemented mobile drill entry, offline persistence and enrollment behavior.
- `/root/backend` (`rescuemesh-backend`) implemented incident classification and migration.
- `/root/dashboard` (`rescuemesh-dashboard`) implemented dashboard rendering for persisted drills.
- `/root/validator` (`rescuemesh-validator`) owned regression tests, integration checks, and browser verification.
- `/root/evidence` (`rescuemesh-evidence-auditor`) checked baseline and authored the six evidence documents.

Current execution UUIDs, model, and reasoning effort are unknown.
