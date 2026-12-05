# Model usage and execution evidence

Capture the exact sanitized prompt sent, agent binding and runtime ID, UTC dispatch and completion, status, owned files and changed paths, test results, Git baseline and diff/commit references where available, and the returned handover. Use [the execution template](templates/execution.json). The coordinator records timestamps as observations and identifies which source provided model metadata. A client model label, agent role and configuration default are not proof of the model actually used on a particular turn.

The ten TOML configs leave model and effort selection to the runtime. Capture verified turn metadata when exposed, or use JSON null. The smoke records use parent rollout SubAgentActivity events, which verified gpt-6.2-sol with low reasoning effort for all four desktop and both native CLI child executions. The original desktop handovers used null fields, which were enriched only in the outer execution records. Historical evidence pack model attribution covers its own dated turns only. [Historical model matrix](../codex-evidence-pack/MODELS_USED.md)

Review evidence with the auditor before sharing externally. Preserve raw execution facts separately from planned workflow descriptions. Link new audited runs from the [evidence pack workflow addendum](../codex-evidence-pack/AGENT_WORKFLOW_ADDENDUM.md).
