# Implementation flow

1. **Intake and planning.** Assign a task ID and capture scope, baseline SHA and acceptance criteria. For a small task the coordinator can establish these directly.
2. **Architecture.** Invoke the architect when changes cross client, server, schema or trust boundaries. Record API payloads, route behavior and errors, schema compatibility and migration order, owners and dependencies before parallel edits.
3. **Implementation.** Delegate only affected stacks. If a contract changes, pause affected writers and issue a revised handover before resuming.
4. **Integration.** Wait for required handovers and reconcile shared files under one owner. Review the aggregate diff and run checks against the integrated state.
5. **Validation.** Use the validation matrix relevant to scope. Treat unavailable required checks as blocked or request an explicit revised acceptance criterion from the user.
6. **Debugging.** On failure, capture the failing check and revision, have the debugger isolate the cause, have the owning agent fix it, reintegrate and rerun the failed and any affected checks. Default to two fix-and-retest cycles per request. Escalate after exhaustion with evidence and recovery options.
7. **Deployment.** If requested, enter AWAITING_APPROVAL with target, revision, expected effects, validation and rollback information. Accept clear user authorization matching that release. After deployment, verify health, revision and scoped checks.
8. **Evidence report.** Summarize actual changes, tests, outstanding items and relevant handovers. Coordinate an evidence audit for competition or release output, or when requested. A local task completes after its validation and evidence requirements are satisfied.

See the [flowchart](diagrams/implementation.mmd), [parallel work](diagrams/parallel.mmd) and [debug loop](diagrams/debug-loop.mmd).
