# Agent architecture

The primary coordinator owns the ledger, shared contracts, integration and final report. In clients that support nested delegation it can hand orchestration to rescuemesh-orchestrator. If the named role can run but cannot spawn children, it returns a task graph to the primary, which does the spawning and preserves ownership of completion.

Agents receive a bounded task with relevant inputs, dependencies, output and file ownership. Parallel writes operate on disjoint files. For updates that must touch the same file, assign a single writer and run contributors in order.

Project-local Codex custom roles are standalone TOML files under .codex/agents. Cursor Markdown definitions remain under .cursor/agents. Agent instructions set role boundaries, while the parent runtime controls effective permissions. [OpenAI Codex subagents](https://learn.chatgpt.com/docs/agent-configuration/subagents)

See the [architecture source](diagrams/architecture.mmd) and [interaction sequence](diagrams/interaction.mmd).
