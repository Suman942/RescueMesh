# Execution records

- [Desktop smoke](desktop-smoke.json) contains four actual dispatches, source-derived timestamps and returned handovers. Metadata in the outer record was verified after handovers were returned. Original handovers retain their original nulls.
- [Native smoke](native-smoke.json) records the two named CLI child runs and the public task prompt used for the parent. The exact child tool prompts were encrypted in source telemetry and are unavailable in the export.
- **Restricted CLI attempt:** exit 1 before turn startup. State store could not open and in-process app-server initialization reported access denied.
- **Ephemeral CLI attempt with normal state access:** parent started. The agent catalog exposed the two names, but spawn failed twice with “no rollout found for thread id.” A shell read also failed because the app runtime provisioning service was unavailable.
- **Persistent, read-only CLI retry:** exit 0. The parent activity recorded both named children starting and completing.

Only reduced, reviewed execution records are included. Timestamps are UTC.
