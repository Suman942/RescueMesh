# RescueMesh project instructions

For requests involving delegation, use the [RescueMesh workflow](docs/agent-workflow/README.md). Route the smallest applicable workflow through the primary coordinator or the project agent named rescuemesh-orchestrator when the runtime supports nested spawning. The coordinator owns integration, the task ledger and final reporting.

Keep agent writes disjoint, freeze shared contracts before parallel edits and run the required validation before closing implementation. Work on existing user changes without overwriting them. Explicit user approval is required for pushes and deployments. Preserve secret values and use synthetic incidents for verification. Report actual executions and mark unavailable model metadata as unknown.
