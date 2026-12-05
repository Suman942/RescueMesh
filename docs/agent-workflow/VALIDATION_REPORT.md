# Validation report

## Native Codex discovery and execution

**Passed with local session persistence.** Codex CLI 0.172.0 discovered and successfully spawned the project agents rescuemesh-orchestrator and rescuemesh-planner by their custom names on 5 December 2026. The primary waited for the named orchestrator's routing result before dispatching the named planner. The returned wording matched the supplied documentation definitions. The parent rollout verifies native starts, completions, model and effort. [Native run evidence](execution-logs/native-smoke.json)

A restricted CLI attempt failed at state initialization. A subsequent ephemeral session reached named agent discovery but both spawns failed because the thread store had no persisted rollout. Local shell execution in that ephemeral run also reported an unavailable provisioning service. The successful read-only retry used ordinary persistence and required no agent shell calls. The CLI test exercised primary-led sequencing. Nested named-agent spawning, named invocation of the remaining eight roles and desktop custom-name discovery were not exercised. [Sanitized attempt notes](execution-logs/README.md)

## Desktop workflow smoke

**Passed using explicit built-in role bindings.** Planner and architecture agents started independently before either handover was received. After both had completed, the primary integrated their proposed wording in the validator's prompt. The dependent worker checked the wording against project sources and passed. The fourth worker audited provenance and execution claims. The parent rollout records overlapping active intervals for the two independent agents. It does not measure when their individual model operations ran. The child handovers report zero edits. [Desktop smoke evidence](execution-logs/desktop-smoke.json)

The demo documents the difference between peer receipt, staging acceptance and operator acknowledgement. It ran no app, device, deployment or Git mutation checks through agents. Lifecycle and deployment gates are defined in the workflow and were outside this read-only smoke scope.
