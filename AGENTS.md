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
- Keep changes small, focused, independently reviewable and compliant with `CONTRIBUTING.md`. Apply the standing owner authorization below to in-scope Android work without requesting per-task approval.
- Run targeted tests and normal PR-required validation as part of the standing authorization. Do not manually dispatch workflows, run release/signing/store-publication jobs, or start unusually expensive optional validation without a separate reason and authorization.

## Standing owner authorization

The repository owner has granted standing authorization, effective 10 December 2026, for autonomous implementation and delivery of focused Android phone/tablet reliability, playback and stream fixes; startup, responsiveness, memory, lifecycle and networking performance improvements; regression tests; small maintenance; and CI/workflow validation fixes that preserve the existing product direction and architecture.

For this scope, do not ask before editing code, adding tests, running targeted tests, creating branches, committing, pushing, opening/updating PRs, responding to review feedback, marking a completed PR ready, or merging after all review and CI gates pass. Record the exact scope and this standing owner authorization in the PR. Continue independent in-scope work when one item is blocked.

This authorization does not cover new major product features or UI redesigns, new dependencies, broad architecture changes or migrations, iOS work during the current Android-focused pass, destructive data/branch operations, force-pushes/history rewrites, secret exposure, production deployment, release/signing/store publication, or actions beyond available connector permissions. Ask only when the proposed change leaves the authorized scope or encounters a genuine permission/decision blocker.

## Required engineering approach

- Start engineering sessions with the Superpowers skill workflow and invoke the relevant specialist skills before implementation.
- For Kotlin, Compose, Android/iOS APIs, frameworks, libraries or dependency changes, resolve the exact version and consult Context7 documentation before editing.
- Use Exa research for significant bugs, performance, concurrency, media parsing, networking and architecture. Compare official specifications, independent sources and real implementations; do not copy code blindly.
- Use GitHub to inspect actual source, history, tests, PRs and CI. Never claim a tool, test, review or build was used unless it actually succeeded.
- Prefer test-first changes, focused diffs, regression coverage and independent review. Preserve existing behavior unless a documented bug or explicit approval authorizes a behavior change.
- Current delivery focus is Android phones and tablets. Keep iOS deferred during this pass; do not drift into Android TV/Fire TV unless explicitly required.
- Do not claim asynchronous background work continues after a chat/session ends. Continue independent tasks while CI is running only while an active execution session is available; otherwise leave a precise handoff.

## Operating procedure

Follow the complete standing procedure in `docs/engineering/continuous-pr-pipeline-operating-standard.md` for every engineering session. Maintain a current PR/CI ledger in the conversation or a durable session note, including exact head SHAs, workflow run IDs, start times, statuses, next revisit times, failure evidence, review state and merge readiness. Re-check live GitHub state at the start of every new chat.
