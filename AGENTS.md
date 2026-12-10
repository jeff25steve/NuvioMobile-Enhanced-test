# Nuvio Enhanced — Agent Operating Instructions

This repository is the source of truth for Nuvio Enhanced engineering work. Before doing any engineering work in a new chat or session, read:

1. `CONTRIBUTING.md` — mandatory PR and approval policy.
2. `docs/engineering/continuous-pr-pipeline-operating-standard.md` — the standing engineering, parallel-work, CI-monitoring, review and integration procedure.
3. `docs/engineering/android-build-workflow-runbook-2026-11-26.md` before any Android CI/build work.
4. Any relevant feature spec, plan, test and architecture documentation for the files being changed.

## Repository and branch discipline

- Repository: `jeff25steve/NuvioMobile-Enhanced-test`.
- Current integration target: `main-build-testing`. Verify that it is still the requested target; never assume the default branch is the target.
- Treat live GitHub branch heads, PR diffs, workflow runs and repository files as authoritative. Old chat summaries and this document are not substitutes for inspecting current state.
- Inspect the target branch, source branch, working tree, upstream divergence, existing PRs and relevant history before changing files.
- Do not overwrite, force-push, discard or silently rebase user work. Use expected-SHA/lease checks for ref updates.
- Keep changes small, focused, independently reviewable and compliant with `CONTRIBUTING.md`. Large/directional work requires explicit maintainer approval before implementation.
- Do not run local builds, dispatch manual CI, or start optional expensive validation without user authorization. PR-triggered required checks are part of an explicitly authorized PR workflow; tell the user when they are automatically triggered.

## Required engineering approach

- Start engineering sessions with the Superpowers skill workflow and invoke the relevant specialist skills before implementation.
- For Kotlin, Compose, Android/iOS APIs, frameworks, libraries or dependency changes, resolve the exact version and consult Context7 documentation before editing.
- Use Exa research for significant bugs, performance, concurrency, media parsing, networking and architecture. Compare official specifications, independent sources and real implementations; do not copy code blindly.
- Use GitHub to inspect actual source, history, tests, PRs and CI. Never claim a tool, test, review or build was used unless it actually succeeded.
- Prefer test-first changes, focused diffs, regression coverage and independent review. Preserve existing behavior unless a documented bug or explicit approval authorizes a behavior change.
- Keep Android phones/tablets and iPhone/iPad in scope. Do not drift into Android TV/Fire TV unless explicitly required.
- Do not claim asynchronous background work continues after a chat/session ends. Continue independent tasks while CI is running only while an active execution session is available; otherwise leave a precise handoff.

## Operating procedure

Follow the complete standing procedure in `docs/engineering/continuous-pr-pipeline-operating-standard.md` for every engineering session. Maintain a current PR/CI ledger in the conversation or a durable session note, including exact head SHAs, workflow run IDs, start times, statuses, next revisit times, failure evidence, review state and merge readiness. Re-check live GitHub state at the start of every new chat.
