# Continuous Engineering and PR Pipeline Operating Standard

**Status:** Standing operating procedure for Nuvio Enhanced engineering.
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`
**Integration target:** `main-build-testing` (verify at the start of every session; never assume it remains unchanged).
**Last grounded review:** 10 December 2026.

**Current delivery focus:** Android phones and tablets. iOS work is deferred during this pass unless the owner explicitly redirects it.

This document is the durable operating contract for future engineering sessions. Read it at the start of every new chat that works on this repository, together with the root `AGENTS.md` and `CONTRIBUTING.md`. Live GitHub state always outranks this document's dated examples.

## 1. Owner authorization and autonomous execution

The repository owner has granted standing authorization, effective 10 December 2026, to independently implement and deliver focused Android phone/tablet reliability and performance improvements within the existing product direction and architecture. The approved scope includes playback and stream reliability, startup/responsiveness, memory and lifecycle, networking/caching, regression tests, small maintenance, and CI/workflow validation fixes.

For work inside this scope, the agent must code rather than stop at recommendations. It may inspect and edit source/tests/docs/workflows, run targeted tests, create branches, commit and push changes, open/update PRs, respond to review feedback, mark PRs ready, and merge once all required checks, independent review, policy and mergeability gates pass. No per-task approval request is required. Record the exact authorization and scope in the PR and keep the owner informed with actual commits, files, tests and outcomes.

Ask only for decisions that genuinely leave this scope: a new major feature or UI redesign, new dependencies, broad architecture changes/migrations, production-data or security/privacy boundary changes, release/signing/store publication, destructive operations, or missing connector permissions. When one item is blocked, continue a different independent in-scope task.

This standing authorization does not permit force-pushes, history rewrites, secret exposure, deleting user work, production deployment or release publication. Normal targeted tests and PR-triggered required CI are authorized; manual workflow dispatch and unusually expensive optional/release validation are not.

## 2. Outcome and priorities

Optimize for production-quality improvements reaching the integration branch, not activity, commit volume, PR count or artificial parallelism.

Priority order:

1. Correctness, user safety, privacy and security.
2. Playback and source-selection reliability.
3. Startup, responsiveness, frame pacing and memory efficiency.
4. Networking, caching, downloads and lifecycle reliability.
5. Platform parity and build/release reliability.
6. UI/UX improvements that fix documented defects or have explicit approval.

Do not trade correctness or platform stability for a benchmark improvement. Do not bundle unrelated work. Do not create a PR unless it solves a real, scoped problem and complies with `CONTRIBUTING.md`.

## 3. Session bootstrap: inspect before acting

At the start of every session:

- Read `AGENTS.md`, `CONTRIBUTING.md`, this document and relevant engineering runbooks/specs.
- Verify repository identity, target branch, current HEAD SHA, working-tree state where available, source branch, remotes/upstream and divergence.
- Inspect open PRs, their base/head branches, latest commit SHAs, review comments, required checks and active/recent Actions runs.
- Identify merged work since the previous session and reconcile any changed base branch before continuing.
- Inspect the exact files, call paths, architecture, tests and history involved in a proposed change.
- Identify existing PRs or commits that already address the same problem. Do not create duplicate PRs.
- Record the session's starting state and unresolved blockers.

Repository branch discipline:

- The intended integration target is `main-build-testing`, subject to live verification.
- The repository default branch may differ. Never infer the integration target from the default branch.
- The `enhanced` branch is an important source of upstream/project changes; inspect divergence and merge/rebase history explicitly rather than assuming it is synchronized.
- Treat actual GitHub branch refs, commit SHAs, diffs and workflow results as the source of truth, not old conversation summaries.

## 4. Research and engineering quality

Use the following tools and evidence standards:

- **Superpowers:** start each engineering session with `using-superpowers`. Use brainstorming for underspecified work; writing-plans for multi-step changes; test-driven development for behavior fixes/features; systematic debugging for failures; verification-before-completion before claiming success; requesting-code-review before integration; finishing-a-development-branch when deciding how to merge.
- **Context7:** before changing Kotlin, Compose, Android/iOS APIs, frameworks, libraries or dependencies, resolve the exact library and version in use and read its current documentation. Apply documented API and lifecycle constraints. If unavailable, say so and consult authoritative vendor documentation.
- **Exa:** use for significant bug investigations, performance work, concurrency, media parsing, networking and architectural decisions. Compare independent sources, original specifications, maintained implementations and alternatives. Cite/record the actual evidence used. Do not copy another repository wholesale.
- **GitHub:** inspect actual repository files, history, tests, branch heads, PR diffs, review feedback, workflow runs and logs. A search result or stale chat summary is not a substitute for source inspection.
- **Tests:** write or update regression tests before implementation where practical. Run the narrowest relevant tests first, then broader validation only when authorized and appropriate.
- **Review:** challenge the proposed fix and your own implementation. Check failure paths, concurrency, cancellation, lifecycle, cache invalidation, platform differences, accessibility, privacy, security, performance and unintended behavior changes.

Never claim that research, a tool call, test, build, review, benchmark or merge happened unless the corresponding successful result was actually observed.

## 5. Parallel workstreams without integration collisions

Maintain multiple independent workstreams when useful. Candidate areas include:

| Workstream | Scope |
|---|---|
| Playback | ExoPlayer/Media3, MPV, decoder recovery, audio/video output, seeking, stream switching |
| Startup/performance | cold/warm startup, critical path, frame pacing, profiling and benchmark integrity |
| Memory/lifecycle | player teardown, caches, image loading, background work, cancellation and resource ownership |
| Networking/data | DNS, HTTP, metadata, caching, downloads, retries and source-provider requests |
| Android | phone/tablet behavior, platform APIs, packaging, permissions and device-specific reliability |
| iOS | Swift/SwiftUI, AV/MPV lifecycle, routing, IPA validation and platform parity |
| UI/UX | documented glitches, accessibility, interaction correctness and approved design work |
| CI/release | workflow reliability, artifacts, signing boundaries, test coverage and release provenance |

Rules for parallelization:

- Parallelize investigation and implementation only when tasks are genuinely independent.
- Before assigning concurrent work, map each task's files, interfaces, dependencies and expected tests.
- Avoid simultaneous edits to the same file or tightly coupled interfaces. If overlap is unavoidable, sequence the shared-file integration explicitly.
- Give each workstream a clear owner, objective, scope boundary, test plan and handoff.
- Prefer several small, reviewable PRs over one mixed PR, but do not split a single inseparable change artificially.
- Continue another independent task while CI runs when the active session permits. Do not wait synchronously for every PR.
- Do not claim autonomous work continues between conversations or after the execution session has stopped.

## 6. Implementation and pre-PR gate

For every proposed improvement:

1. State the problem, user-visible or engineering impact, evidence and acceptance criteria.
2. Check whether an existing PR, issue, spec or approved request already covers it.
3. Inspect the complete relevant data/control flow and existing tests.
4. Confirm the change is permitted by `CONTRIBUTING.md`; apply the standing owner authorization in Section 1 to in-scope Android reliability/performance changes. Obtain additional approval only for work outside that scope.
5. Resolve exact library/API versions and research where required.
6. Add a regression test or reproducible validation before changing implementation where practical.
7. Make the smallest effective change. Avoid unrelated refactors, drive-by formatting, new dependencies or broad architecture changes.
8. Run targeted tests and relevant local validation under the standing owner authorization; inspect their actual output.
9. Review the complete diff, test changes, generated files and possible regressions.
10. Request an independent review for significant or risky work.

Before opening a PR, verify:

- One problem and a clear scope.
- Correct base branch and source branch.
- No duplicate PR or existing equivalent implementation.
- Tests and evidence are accurately described.
- PR template is complete.
- Required approval and linked issue are present where policy requires them.
- No secrets, local machine files, generated junk or unrelated files are included.
- The proposed change does not conflict with current target-branch changes.

## 7. PR creation and CI run discipline

Open a focused PR as soon as its implementation and pre-PR review are ready. Do not hold completed work merely because a different PR's CI is still running.

At PR creation, record:

- PR number, title, URL, source branch and base branch.
- Exact head commit SHA and base SHA.
- Changed files and concise scope.
- Required checks and workflows expected to run.
- Workflow run IDs, names, URLs and start timestamps as soon as GitHub reports them.
- Initial next-inspection time and current review/merge status.

### Freeze a PR while CI is validating its head

A current repository inspection on 10 December 2026 found that `.github/workflows/pr-full-debug-build.yml` uses a per-PR concurrency group with `cancel-in-progress: true`. Therefore, pushing another commit to the same PR can cancel an in-progress full Debug build. Re-check every relevant workflow's concurrency settings at the start of a session because they can change.

Operating rule:

- Finish the planned implementation and review before triggering the main CI cycle.
- Once CI starts, avoid pushing further commits to that PR while its required checks are running.
- Continue independent work on other branches/PRs.
- If a genuine defect requires a correction, make the smallest focused correction, record that the previous run is now obsolete/cancelled, and track the new head SHA and replacement run IDs.
- Never treat a successful run on an older SHA as validation of the latest PR head.

PR-triggered checks may start automatically when a PR is opened or updated. Normal PR-triggered validation and targeted local tests are authorized. Do not manually dispatch workflows or start unusually expensive optional/release builds without separate authorization. If a PR's normal required checks are automatically triggered by an explicitly authorized PR workflow, report that clearly.

## 8. CI monitoring and timing calibration

Use a measured revisit schedule rather than continuous polling.

Initial operating cadence:

- First revisit approximately 10 minutes after a workflow starts.
- While still running, revisit approximately every 10 minutes.
- Investigate immediately if a job exceeds its normal duration, becomes stalled, stops producing progress, or reports a failure.
- Adjust the cadence as actual workflow duration data accumulates.

For each workflow family, measure completed runs separately. Record run ID, workflow name, branch, head SHA, start time, completion time, duration and conclusion. Calculate sample count, median and average; use percentiles when the sample is large enough. Do not combine different workflow types or branches without explaining the grouping. Do not treat a tiny sample as a stable baseline.

At each revisit:

1. Query the actual workflow run and job status.
2. Confirm the run's head SHA still matches the PR head.
3. Inspect job-level status and identify the slow or failed step.
4. For failures, retrieve the actual failed-step logs and relevant artifacts.
5. Classify the cause (source, test, environment, infrastructure, configuration, flaky or unknown) with evidence.
6. Continue independent development while checks run.
7. Update the ledger and next revisit time.

Do not repeatedly poll a healthy run before its scheduled revisit. Do not report a run as passed, failed or stalled based only on an outdated status snapshot.

## 9. Failure correction loop

When CI or review finds a problem:

- Read the actual failure log or review comment first.
- Reproduce or isolate the failure with the narrowest authorized test.
- Find the root cause before editing; do not patch symptoms or weaken tests to get green.
- Check whether the failure is caused by the PR, the base branch, toolchain drift, infrastructure or an unrelated flaky dependency.
- Make a focused correction and add regression coverage.
- Review the full updated diff and re-run relevant validation.
- Push only when ready; account for workflow cancellation/restart behavior.
- Record old run IDs as superseded and track the new SHA/run IDs.
- Keep unrelated work moving in separate workstreams.

If the evidence is insufficient, mark the cause unknown and gather more evidence rather than guessing.

## 10. Independent review and merge gate

A PR is merge-ready only when all applicable conditions are satisfied:

- Latest PR head SHA has passed every required check.
- No required check is pending, cancelled, skipped unexpectedly or tied only to an older SHA.
- Required tests and platform validation match the risk and scope.
- The full diff has been independently reviewed; comments are resolved or explicitly accepted.
- The PR still complies with `CONTRIBUTING.md` and approval requirements.
- Base branch is current enough to integrate safely; conflicts and changed interfaces are reconciled.
- No known regression, unresolved blocker or missing evidence remains.
- Merge strategy is appropriate and does not discard commits or user work.

Do not merge just because the build is green. Do not merge a draft PR. Do not bypass required checks or repository protections. Merge in-scope work under the standing owner authorization when every repository rule and gate above is satisfied; no per-PR approval request is needed.

After merging:

- Verify the PR is actually merged and capture the merge commit SHA.
- Re-read the integration branch HEAD.
- Reconcile remaining PRs against the new base.
- Re-check duplicate/conflicting changes and dependencies.
- Re-run or await checks that are required for the new integration state.
- Update the ledger and select the next highest-value independent task.

## 11. Persistent PR/CI ledger

Maintain a ledger for the active session. It may live in the conversation handoff or a dated engineering note, but it must be reconstructable in a new chat from live GitHub state.

Minimum fields:

| Field | Required content |
|---|---|
| PR | Number, title, URL, draft/open/merged state |
| Branches | Head branch and base branch |
| Revisions | Current head SHA and base SHA |
| Scope | Changed files and objective |
| CI | Workflow run ID, name, URL, status and conclusion |
| Timing | Start time, next revisit time, finish time and duration |
| Evidence | Failed step/log reference, artifacts and diagnosis |
| Review | Reviewer, findings, resolution and remaining risks |
| Integration | Merge readiness, merge commit SHA and follow-up |

Never put credentials, tokens, private keys or secret values in the ledger. A ledger is a snapshot, not an authority: refresh it from GitHub at every new session.

## 12. New-chat and handoff protocol

At the start of every new chat working on Nuvio Enhanced:

1. Read root `AGENTS.md` and this document.
2. Re-query GitHub for branch heads, open PRs, current CI runs and merged changes.
3. Reconcile the current state against the last available ledger or conversation handoff.
4. Identify any stale head SHA, superseded run, failed check, review request or integration dependency.
5. Continue the highest-value independent task without asking the user to repeat context already present in repository files or live GitHub state.

At the end of a session or when pausing, provide a compact handoff: what changed, exact PRs/branches/SHAs, run IDs and start times, what is still running, next revisit time, blockers and next independent task.

Important execution limitation: work is not guaranteed to continue after the conversation or active execution session stops. Do not promise background monitoring or autonomous progress between chats. A new chat must resume by re-reading this document and refreshing live state.

## 13. Current-state and policy maintenance

This is a standing process, not a frozen snapshot. Re-check workflow triggers, concurrency groups, branch protections, required checks, PR template, contribution rules and toolchain documentation before relying on them. Update this document when the repository's actual policies or workflows change. Keep historical timing data and example run IDs dated and distinguish them from current state.
