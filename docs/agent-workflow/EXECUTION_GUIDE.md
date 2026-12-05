# Execution guide

Start a fresh Codex session rooted at RescueMesh with project config available. Ask:

> Use the project agent rescuemesh-orchestrator to coordinate this change. Delegate only the required RescueMesh specialists. Follow docs/agent-workflow and record the handovers. Task: <describe the change>.

If the orchestrator can be discovered but cannot spawn children, the primary uses its proposed task graph and dispatches the named specialists itself. If custom names are unavailable in the current tool interface, ask the primary to bind each role to an available built-in agent and pass the corresponding project definition as explicit instructions. Record the actual binding, rather than claiming discovery of a named native role. If there is no subagent interface, use sequential manual handovers or a client with delegation support and record which steps ran.

To add an agent, create a standalone .codex/agents/<name>.toml with name, description and developer_instructions. Use a matching filename and unique name. Assign a narrow scope, prerequisites and handover requirements. Add it to the responsibility catalog and recipes that need it. Optionally mirror it in .cursor/agents for Cursor. Restart the session and request a named, read-only smoke task. Verify a real spawn and result in the activity or event log. [OpenAI Codex subagents](https://learn.chatgpt.com/docs/agent-configuration/subagents)

## CLI discovery smoke

From the repository root, use a read-only session with normal persistence:

    codex exec --sandbox read-only "Invoke rescuemesh-orchestrator by name. Ask for a no-edit routing plan for a README clarification. Wait for the result, then ask the named planner for one sentence."

Check actual spawn and completion events in the session activity. In the tested CLI version, ephemeral mode prevented the spawned agent from loading its parent rollout. Normal persistence succeeded. This probe grants no deployment approval.
