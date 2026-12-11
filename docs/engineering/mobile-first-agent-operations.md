# Mobile-first Nuvio agent operations

This file is the shared control contract for the three Nuvio ChatGPT automations.

## Execution model

- The operator works from ChatGPT on Android. No operator laptop, terminal, local checkout, local daemon, or awake workstation is assumed.
- ChatGPT scheduled tasks are finite cloud invocations. They do not retain a local repository/worktree across web runs. Every run refreshes live GitHub state.
- GitHub branches, PRs, commit SHAs, workflow runs, review state and this contract are durable state. The scheduled tasks are workers, not the database.
- Never claim continuous work between task invocations. Continue within the current invocation while tools/runtime remain.

## Roles

- Engineering Loop: Android phone/tablet product code, regression tests, enhanced-to-target ports. Opens/updates PRs. Never merges.
- Quality & Performance: Android test/benchmark/profile/diagnostic/CI infrastructure and independent regression coverage. Opens/updates PRs. Never merges.
- PR Recovery Sweep: PR metadata/templates, independent review, safe base reconciliation, exact-head CI diagnosis, and the only lane permitted to merge when all repository gates pass.

## Ownership / conflict protocol

Before an edit, assign each candidate to one lane and record path ownership. No two lanes edit the same branch or overlapping source/test/workflow files. If ownership is unclear, stop mutation on that candidate and select another. Recovery must not alter owner code branches. Quality must not duplicate Engineering product behavior. Engineering must not change Quality CI contracts.

## Shared state / handoff

For each active work item record:
- `work_id`: stable `PR#<n>:<head_sha>:<action>` or deterministic `enhanced:<commit_sha>:<path>`
- owner lane
- PR/branch and full head/base SHAs
- owned paths
- acceptance criterion
- last verified state and source (GitHub API result, exact run ID, review/thread ID)
- failure class: source / test / workflow / infrastructure / transient / approval / dependency / unknown
- retry count and last failure signature
- next action and revisit condition

A handoff is current only if its PR head/base and workflow run IDs still match live GitHub. Otherwise reconcile it and mark previous evidence superseded. Never treat previous task prose as authority.

## Work scheduling

- Maintain a small rolling queue: 3–5 evidence-backed, independent candidates per implementation lane; Recovery tracks actionable PRs only.
- Process one candidate to a useful checkpoint (reproduced, test added, fix, verified, PR opened/updated) then immediately continue another independent item.
- Pending healthy CI is a background state, not a blocker. Do not poll before the next meaningful revisit.
- Failed candidate: one bounded diagnosis, one useful retry only if tool failure may be transient, then switch. Retry source/test failure only after a new fix; do not loop unchanged failures.
- Do not use hard quotas for commits/PRs. Prefer actual verified delivery over activity.

## Verification levels

Keep separate:
1. source inspected,
2. change authored,
3. local test executed,
4. exact-head CI registered,
5. exact-head CI passed,
6. independent review,
7. required approval,
8. merged and target SHA verified.

Never promote one level from evidence belonging to an older head. Physical-device benchmarks must be labelled separately from host/emulator CI and include device/build/iterations/metric context.

## Mobile-first operating policy

- All setup that requires desktop/web-only functionality must be a one-time prerequisite, never a recurring dependency.
- Use GitHub cloud CI for Gradle builds/tests and repository automation. Never rely on an Android phone's local filesystem or terminal for repository operations.
- Keep outputs compact and actionable for phone review: PR link, exact SHA, changed-file summary, tests and checks, blocker/decision request.
- No new daemon, self-hosted runner, Codespaces, local MCP bridge, or laptop requirement without explicit owner approval.
- Never add a fourth ChatGPT scheduled task while the account task cap is three. Improve the three owned tasks instead.
- Event-driven ChatGPT GitHub Tasks are not assumed available. Check current plan and trigger UI before considering them; the current account/plan may not support event triggers.

## Tools and research

- GitHub: authoritative source for repo state, diffs, PRs, Actions, checks, review threads and safe operations.
- Exa: use only for unresolved, high-impact engineering or automation questions. Prefer current first-hand practitioner system reports and primary product docs; distinguish shipping features from announcements.
- Context7: resolve current documentation before relying on a library/API/CLI contract or implementing a GitHub automation framework.
- Superpower: use relevant current skills: using-superpowers; TDD; systematic-debugging; writing-plans for multi-step changes; verification-before-completion; requesting-code-review and finishing-development-branch where applicable.
- If a connector or skill is unavailable, retry once, use the next documented source, and keep moving on independent work. Do not report a tool as used when it failed.

## Safety

No force push, branch deletion, history rewrite, secret exposure, check weakening, manual workflow dispatch, deployment, signing, release publication, or policy/protection bypass. Recovery merges only after fresh exact-head checks, independent review, correct approval, current/safe base, and clean threads.

## Resume

At each run start, verify this file SHA, target branch SHA and active PR heads. Update this file only when the shared contract materially changes; do not churn it as a per-run diary.