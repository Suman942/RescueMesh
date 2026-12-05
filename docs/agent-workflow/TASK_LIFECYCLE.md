# Task lifecycle

- PENDING → PLANNING, DEBUGGING or VALIDATING for intake, defect investigation or validation-only work.
- PLANNING → ARCHITECTURE, IMPLEMENTING or VALIDATING based on scope.
- ARCHITECTURE → PLANNING if requirements need revision, otherwise IMPLEMENTING.
- IMPLEMENTING → INTEGRATING → VALIDATING.
- VALIDATING → DEBUGGING on a correctable failure, AWAITING_APPROVAL for a requested and validated release, or COMPLETED after required evidence is recorded.
- DEBUGGING → IMPLEMENTING on an identified fix, VALIDATING for a verified environmental recovery, or FAILED when the configured retry budget is exhausted and required checks remain unsuccessful.
- AWAITING_APPROVAL → DEPLOYING only upon explicit matching approval. Return to VALIDATING when revision, target or requirements change.
- DEPLOYING → COMPLETED after smoke checks and evidence. An unsuccessful or ambiguous release goes to BLOCKED or FAILED with observed remote state.
- Any active phase may move to BLOCKED for a genuine dependency or to FAILED for an unrecoverable outcome. Remember the preceding phase and resume it only once the blocker is cleared and any approval is still current. For a new attempt after FAILED, create a new task ID linked to the previous ledger. COMPLETED and FAILED are terminal for that attempt.

See the [Mermaid lifecycle](diagrams/lifecycle.mmd) and [approval flow](diagrams/deployment.mmd).
