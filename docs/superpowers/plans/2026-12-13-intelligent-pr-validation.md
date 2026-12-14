# Intelligent PR Validation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace duplicated, unconditional PR build decisions with a tested conservative validation plan, reuse build setup where both Android distributions are affected, and trial affected-test analysis without making it merge-critical.

**Architecture:** A standard-library Python planner classifies exact PR diff paths and fails open. Existing workflows execute it from a separate trusted base checkout and retain their stable check contexts while gating expensive jobs; an optional pinned `kt-affected` workflow publishes shadow plans only.

**Tech Stack:** Python 3 standard library + unittest, GitHub Actions YAML, Gradle Actions v6, kt-affected v0.7.0.

**Spec:** `docs/superpowers/specs/2026-12-13-intelligent-pr-validation-design.md`

## Global Constraints

- Target branch is `main-build-testing`; repository default/comparison branch remains `enhanced`.
- Android builds use Temurin Java 17 and the repository's checked-in Gradle Wrapper.
- Gradle Actions remains `gradle/actions/setup-gradle@v6`.
- PRs use read-only GitHub token permissions and read-only Gradle cache access.
- PR classifier/action code is loaded from the exact base commit in a separate `trusted/` checkout; only the PR head object is fetched for the diff. A PR cannot change the logic selecting its own validation lanes.
- CI-only edits run planner/workflow contract tests without forcing APK, profile or host-test execution; app/build changes still use conservative affected lanes or broad fallback.
- Existing host regression tests execute freshly; do not enable build-cache reuse for the protected baseline host test task.
- Keep the existing PR job/check names; do not modify branch protection or rulesets.
- `kt-affected` is pinned to commit `cd95bb9fb07e7e1d2eac35b6689b410b35c5b0f6`, binary release `v0.7.0`, shadow-only.
- Unknown paths or diff errors must enable broad validation, never skip it.

## Review Focus

- Draft-to-ready transitions must start validation; draft syncs must not start heavy runners.
- An unavailable base/head commit or failed `git diff` must select broad checks.
- Full-only and Play Store-only changes must not accidentally omit shared source or the opposite distribution.
- A baseline-profile or Gradle build-logic change must still run profile/build contract checks.
- A failing or empty kt-affected plan must never change required test execution or overall PR status.

---

### Task 1: Deterministic validation planner and tests

**Files:**
- Create: `scripts/ci/pr-validation-plan.py`
- Test: `scripts/tests/test-pr-validation-plan.py`

**Interfaces:**
- Produces `classify_paths(paths, draft=False)` returning a JSON-serializable dictionary with boolean lane fields, a mode, changed-file count and human-readable reasons.
- Produces CLI flags `--base-sha`, `--head-sha`, `--draft`, and `--event-name`; writes key/value outputs to `GITHUB_OUTPUT` and a summary to `GITHUB_STEP_SUMMARY`.
- If git diff fails or no exact diff is available, CLI calls the classifier's conservative fail-open path.

- [ ] **Step 1: Write tests first.** Cover shared sources, Full-only sources, Play Store-only sources, docs-only changes, build-logic changes, baselineProfile-only changes, Media3 source versus docs, unknown files, drafts, and fail-open errors.
- [ ] **Step 2: Run the tests and verify RED.** Run `python3 scripts/tests/test-pr-validation-plan.py`; expected: import failure because planner does not yet exist.
- [ ] **Step 3: Implement the planner.** Use explicit path-prefix/pattern groups; do not shell out for classification. Use `git diff --name-only --no-renames BASE...HEAD` only for obtaining changed paths. Emit stable JSON and GitHub outputs.
- [ ] **Step 4: Run the tests and verify GREEN.** Run `python3 scripts/tests/test-pr-validation-plan.py`; expected: all unit tests pass.
- [ ] **Step 5: Commit** `ci: add conservative PR validation planner`.

### Task 2: Trusted planner invocation

**Files:**
- Modify: `.github/workflows/pr-full-debug-build.yml`
- Modify: `.github/workflows/pr-playstore-debug-build.yml`
- Modify: `.github/workflows/android-startup-benchmark-contract.yml`
- Modify: `.github/workflows/test-media3-source-patches.yml`

**Interfaces:**
- Checkout the trusted base (or `main-build-testing` for PRs targeting `enhanced`) into `trusted/`.
- Fetch the exact PR head ref without executing its code.
- Run `python3 scripts/ci/pr-validation-plan.py` from `trusted/`; if the base lacks the script on the initial rollout, extract only that exact script file from the event head SHA.
- Pass planner outputs through `GITHUB_OUTPUT` to the gated jobs.

- [ ] Verify every workflow uses the trusted checkout and exact base/head SHAs.
- [ ] Verify the initial rollout fallback only copies the planner script and does not execute candidate workflows/actions.
- [ ] Verify the draft, fail-open and manual-dispatch cases.
- [ ] Commit `security(ci): execute base-trusted PR planner`.

### Task 3: Route Android distribution builds through the planner

**Files:**
- Modify: `.github/workflows/pr-full-debug-build.yml`
- Modify: `.github/workflows/pr-playstore-debug-build.yml`

**Interfaces:**
- Both workflows execute the trusted base planner directly with exact PR base/head SHAs.
- The Full workflow keeps job name `Build fullDebug APK`; it builds Full when requested and additionally builds Play Store in the same job when both lanes are requested.
- The Play Store workflow keeps job name `Build Play Store debug APK`; it runs only for Play Store-only PR changes or explicit manual dispatch.
- Profile instrumentation/profile-capture steps run only when `run_profile_variants` is true.
- PR cache is read-only and encrypted configuration-cache state uses `secrets.GRADLE_ENCRYPTION_KEY`.

- [ ] **Step 1: Add workflow-contract tests** for draft guards, ready-for-review activity, planner dependencies, profile gating, and the two-distribution single-job path.
- [ ] **Step 2: Run tests and verify RED.**
- [ ] **Step 3: Add planner jobs/outputs and conditional build jobs** while retaining current job identifiers/names.
- [ ] **Step 4: Consolidate common Full + Play Store debug work in the Full workflow**, keeping distribution properties separate per Gradle invocation. Upload each APK separately. Keep manual dispatch capable of building both.
- [ ] **Step 5: Gate the standalone Play Store workflow** to Play Store-only PRs (or manual dispatch).
- [ ] **Step 6: Run workflow contract, YAML parse and planner tests.**
- [ ] **Step 7: Commit** `ci: route Android PR builds by affected distribution`.

### Task 4: Separate host, benchmark and Media3 validation lanes

**Files:**
- Modify: `.github/workflows/android-startup-benchmark-contract.yml`
- Modify: `.github/workflows/test-media3-source-patches.yml`

**Interfaces:**
- The startup workflow's contracts job consumes `run_benchmark_contracts`; the reusable host job consumes `run_host_regression`.
- The Media3 source workflow consumes `run_media3_source_tests`; its current write-free source patch tests remain isolated from the post-merge AAR build.
- Draft PRs skip these heavy lanes; manual dispatch still runs them.

- [ ] **Step 1: Add contract tests** proving docs-only changes skip Android lanes, source/contract changes run the correct lane, and draft jobs are guarded.
- [ ] **Step 2: Run tests and verify RED.**
- [ ] **Step 3: Implement separate lane conditions**, adding `ready_for_review` and `converted_to_draft` activities without workflow-level path filters.
- [ ] **Step 4: Run YAML parse, workflow-contract and planner tests.**
- [ ] **Step 5: Commit** `ci: scope host benchmark and Media3 PR checks`.

### Task 5: Pinned affected-test selector in shadow mode

**Files:**
- Create: `.github/workflows/pr-validation-shadow.yml`
- Create: `docs/engineering/pr-validation-shadow-trial.md`

**Interfaces:**
- PR head is checked out at `github.event.pull_request.head.sha` with `fetch-depth: 0`.
- Use `chrisjenx/kt-affected@cd95bb9fb07e7e1d2eac35b6689b410b35c5b0f6` with `version: v0.7.0` and exact base SHA.
- Any selector failure is non-blocking and reported; selected tests are never run or skipped by this workflow.
- On successful analysis, upload the JSON plan as an artifact with a bounded retention.

- [ ] **Step 1: Add a static workflow contract test** verifying immutable action pin, explicit CLI version, exact base/head checkout and non-blocking behavior.
- [ ] **Step 2: Run tests and verify RED.**
- [ ] **Step 3: Add the shadow workflow and trial protocol** including known limitations and the evidence required before considering gating.
- [ ] **Step 4: Run YAML parse and workflow-contract tests.**
- [ ] **Step 5: Commit** `ci: trial kt-affected without gating PRs`.

### Task 6: Final verification and PR

**Files:**
- Review all changed files in this plan.

- [ ] Run `python3 scripts/tests/test-pr-validation-plan.py`.
- [ ] Run all new workflow contract tests.
- [ ] Parse every changed workflow/action YAML file with Ruby Psych, accounting for GitHub's `on` key YAML 1.1 behavior.
- [ ] Run shell syntax checks on changed scripts.
- [ ] Inspect action SHA, input/output names, branch event types and skipped-required-check semantics.
- [ ] Confirm no Android Gradle build or benchmark was started by local verification.
- [ ] Create a draft PR against `main-build-testing`, then inspect its exact changed files, commits and GitHub checks.
- [ ] Request independent review of the final diff; fix all Critical and Important findings.
- [ ] Mark ready only after the actual GitHub workflow results support the claims. Do not merge automatically.
