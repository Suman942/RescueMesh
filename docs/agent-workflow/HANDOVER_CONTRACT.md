# Handover contract

Use [handover.json](templates/handover.json) at completion and when blocked or failed. The coordinator sends task ID, ownership, input requirements and prerequisites before dispatch. A worker returns the same ID, its actual binding, responsibility, completed work, changed files, decisions, dependency IDs or artifacts, test results, known issues, completion status, suggested next agent and evidence refs.

Model and reasoning effort use verified values or JSON null. An unchanged file list is an empty array. Test results describe check, status, observed result and evidence. Test status values are passed, failed, skipped, blocked and not_run. Return COMPLETED, BLOCKED or FAILED for the assignment. The coordinator may reject a handover with missing fields, incorrect ownership, unsatisfied acceptance criteria or unsupported claims, and return it for correction before dispatching dependants.
