# Workflow recipes

Choose one primary recipe and add only phases necessary to satisfy the request. The coordinator always manages handovers, integration and evidence.

- **New feature:** planner if scope is nontrivial → architect if contracts change → affected stack owners → integration → validator.
- **Bug fix:** debugger → affected owner → integration → validator. Use the planner or architect only for broader ambiguity.
- **Android only:** Android → scoped unit/build/lint. Add physical devices when the changed behavior depends on radio, lifecycle or permissions.
- **Backend only:** Backend → unit and API checks. Add disposable PostgreSQL for persistence or migration work.
- **Dashboard only:** Dashboard → production build and targeted UI verification. Add API checks if payloads or authorization changed.
- **Full stack:** planner → architect → freeze contracts → dispatch independent Android, Backend and Dashboard owners in parallel where useful → integrate → end-to-end validator.
- **Testing and validation:** validator reads acceptance conditions and the revision. Use debugger and owner only after an actual failure and only when fixes are authorized.
- **Deployment:** validate current release → request explicit approval → deployment agent → health and revision checks → evidence review.
- **Documentation:** coordinator edits small changes. Delegate planner or architect for scope and claims when needed, then validate references and accuracy. Use evidence auditor for sensitive or submission documentation.
- **Codex Evidence Pack:** evidence auditor collects actual refs and model provenance → coordinator authors the pack → auditor checks claims, links, credentials and missing evidence. Invoke validator only for requested fresh testing.
