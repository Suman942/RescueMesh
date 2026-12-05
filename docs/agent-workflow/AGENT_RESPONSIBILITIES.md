# Agent responsibilities

- **Planner.** Takes the user request and project requirements. Returns scope, sequencing, acceptance criteria and open decisions.
- **Architect.** Takes scoped requirements, API definitions and schema. Returns boundary decisions, interface and migration contracts, and ownership for shared files.
- **Android.** Takes Android work and agreed contracts. Owns referenced files under android/ and returns build, unit and lint evidence.
- **Backend.** Takes API or migration work. Owns assigned backend/ files and returns endpoint, migration and database-test evidence.
- **Dashboard.** Takes web work and agreed API behavior. Owns assigned dashboard_web/ files and returns compile and UI verification.
- **Debugger.** Takes a precise failure and reproduction evidence. Returns a supported root cause and proposed correction. The implementation owner applies the correction unless the coordinator transfers ownership explicitly.
- **Validator.** Takes the integration revision and required checks. Returns outcomes and reproducible failure evidence. Keeps prior results and unrelated tests distinguishable from current runs.
- **Deployment.** Takes a tested revision, target and explicit approval. Returns deployment events and health observations. Use read-only release checks before approval.
- **Evidence auditor.** Takes selected prompts, sanitized runs, handovers and repository references. Returns evidence links, gaps and provenance findings.
- **Orchestrator.** Takes the request and constraints. Owns classification, task selection, dependency and file locks, integration, gates and reporting.

The original nine agents overlap on implementation tests, debugging and evidence. The owner runs local checks, the validator owns the final gate and the debugger diagnoses failures. Evidence is recorded by each worker and consolidated by the auditor. The original set lacked explicit integration ownership, retry tracking, approval state, a common handover and a fallback path; the coordinator covers those gaps.

Read-only assignments forbid edits by instruction. Actual sandbox, approval mode and available tools are inherited from the parent. Deployment and push authorization come from the user.
