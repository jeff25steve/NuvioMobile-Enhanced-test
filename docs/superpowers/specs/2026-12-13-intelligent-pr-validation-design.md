# Intelligent PR Validation — Design

**Date:** 2026-12-13  
**Target branch:** `main-build-testing`  
**Status:** Approved for implementation by the user

## Intent

Reduce wasted CI runner time and shorten useful feedback for Nuvio Mobile Enhanced without weakening the evidence required to merge Android, Kotlin Multiplatform, playback, networking, Media3, or build-system changes.

The system must validate the change rather than blindly apply one expensive checklist to every PR. Drafts receive inexpensive policy/description feedback; ready PRs receive a deterministic, explainable validation plan. A promising Kotlin/KMP affected-test selector is introduced as a non-blocking experiment, not as a merge gate.

## Goals

- Avoid Android builds and regression suites for draft PRs.
- Classify changed files once using a version-controlled, tested, deterministic planner.
- Route changes to Full, Play Store, host-regression, benchmark-contract and Media3 checks.
- Combine Full and Play Store debug builds in one runner when both variants are affected, reusing one checkout, SDK/toolchain setup, Gradle daemon and local build cache.
- Run profile/Macrobenchmark compile variants only for profile/build-logic changes that warrant them.
- Keep Media3 source-patch qualification separate from the expensive seven-AAR build; publish/stage AARs only on trusted integration-branch pushes.
- Use Gradle setup-gradle caching correctly, including encrypted configuration-cache state and read-only PR cache access.
- Trial `kt-affected v0.7.0` in shadow mode, pinning its action to an immutable commit and recording its plan as an artifact.
- Keep all required validation conservative: classifier errors and unknown changes fail open to broad checks; the experimental selector cannot skip tests.
- Preserve established PR check names and branch-protection behavior until required-check configuration can be independently inspected.

## Non-goals

- No immediate use of affected-test results to skip required test tasks.
- No changes to protected-branch rules, rulesets, merge policy, or release signing.
- No automatic merging of PRs.
- No forced Gradle configuration-cache/build-cache changes that alter build semantics.
- No post-merge benchmark removal. The existing integration-branch startup benchmark pipeline remains the comprehensive build/canary path.

## Approaches considered

1. **Scattered workflow path filters.** Rejected as the primary design. They duplicate policy across workflows and can leave required checks pending when a whole workflow is skipped by GitHub path filtering.
2. **Central deterministic change planner with conditional jobs.** Selected. It provides one auditable classification contract, conservative fallback, and skipped jobs can report success while still preserving workflow check contexts.
3. **Predictive test selection as a required gate immediately.** Rejected for now. `kt-affected` v0.7.0 reports strong replay results but still documents missed failures and its own early/0.x status. It will run in shadow mode to collect Nuvio-specific evidence before any consideration of gating.

## Validation-plan contract

A Python standard-library planner receives the exact PR base/head SHAs and event/draft metadata, computes the three-dot changed-file list, and emits JSON plus GitHub Actions outputs. It never uses a partial diff silently. Workflows execute the script directly from a separate trusted checkout. If the trusted base does not yet contain the script during the initial rollout PR, that exact planner file is extracted by SHA from the PR head as a one-time bootstrap; after merge the base copy is authoritative.

For PR events, the planner script is executed from the exact base commit in a separate `trusted/` directory. The workflow fetches the PR head ref only to make the event's exact head SHA available for the diff. The classifier therefore cannot be weakened by a PR changing its own planner. During the first rollout only, if the base does not yet contain the new script, the workflow extracts that single file by the exact event head SHA; after merge the base copy is authoritative. If the exact head object is unavailable (for example after a force-push), planner execution fails and the downstream validation jobs fail closed rather than reporting success.

CI-only edits (workflow YAML, action definitions and the planner itself) select the contract-validation lane, not Android APK/profile builds or host tests. The contract lane runs planner unit tests, workflow contract tests and YAML parsing. Gradle/build configuration and unknown source/tool inputs retain broad fail-open behavior.

The planner returns these lanes:

- `run_full_debug`
- `run_playstore_debug`
- `run_host_regression`
- `run_benchmark_contracts`
- `run_profile_variants`
- `run_media3_source_tests`

Rules:

- Draft PRs return all heavy lanes false; they still receive lightweight PR-template feedback.
- Shared Android/Kotlin source affects both distributions.
- Full-only or Play Store-only source affects only its distribution unless shared/build logic also changed.
- Gradle/build logic, wrapper/catalog, native build or unknown implementation inputs choose conservative broad validation.
- `baselineProfile` changes select profile-variant validation and benchmark contracts without forcing unrelated debug APKs.
- Media3 patch/manifest/apply/build-pipeline inputs select source-patch tests. Documentation-only Media3 changes do not rebuild AARs.
- Documentation-only and PR-body-only changes do not trigger Android builds.
- A diff failure, empty/unavailable change list, or unknown implementation input fails open to broad validation (except draft gating).

## Workflow design

### Android distribution builds

The existing `PR Full Debug Build` workflow remains the canonical PR build workflow and retains its current job/check name for compatibility. It builds the Full debug APK when required and builds Play Store debug APK in the same job when both distributions are affected. If only Play Store-specific code changes, the dedicated Play Store workflow runs instead. If both are affected, the dedicated workflow skips to avoid a second runner/build.

Macrobenchmark instrumentation and non-minified profile-capture variants are conditional on profile/build-system changes, rather than being built on every ordinary feature PR. They remain covered by the existing startup-profile integration-branch pipeline after merge.

### Regression and contract checks

The startup contract workflow separates cheap benchmark/workflow contract tests from the reusable Android host regression suite. Each lane is conditional on the planner; neither is triggered on a draft. The host regression workflow keeps its full real execution and baseline-aware diagnostics.

### Media3

Media3 patch-application and source host tests run for relevant ready PRs. The seven-AAR native build remains post-merge on `main-build-testing`, where successful outputs are verified and staged atomically. No PR needs write permissions to qualify patches.

### Shadow test selection

A separate optional workflow runs `chrisjenx/kt-affected` pinned to release commit `cd95bb9fb07e7e1d2eac35b6689b410b35c5b0f6`, with binary version pinned to `v0.7.0`. It checks out the exact PR head with full history, compares to the exact base SHA, and uploads its JSON plan. Any error is recorded as a shadow-analysis failure and does not affect required checks or test execution.

No selected tests are executed or omitted based on this plan. BuildSrc, reflection, integration, non-JVM and other unsupported/uncertain cases remain under existing broad validation.

## Cache and security rules

- PR Gradle caches are read-only.
- Share the repository's existing `GRADLE_ENCRYPTION_KEY` with `setup-gradle@v6` so eligible configuration-cache data can be safely restored.
- Keep the long-lived integration branch cache-writable only in trusted push workflows; do not allow PRs to write shared cache state.
- Keep contents permissions read-only for validation.
- Do not use cache reuse to mask required real host-test execution; the baseline gate continues to enforce fresh host tests.
- Pin the experimental third-party action by immutable commit; use the release's pinned CLI version and checksum-verifying installer.

## Compatibility and rollout

- Existing required job/check names are retained where practical; whole workflows are not skipped with path filters.
- Required branch-protection checks were not readable through the connected GitHub integration. No rulesets or required-check settings will be modified in this work.
- The planner and its tests are introduced with workflow routing; during the first rollout only, a missing base-branch planner is bootstrapped from the exact rollout PR head SHA. Once merged, subsequent PRs execute the immutable base-branch planner directly.
- The experimental selector remains informational until enough Nuvio PRs have been shadow-replayed and its misses/uncertainty are understood.
- Compare runner minutes, validation wall time, build count, cache-hit rate, shadow selector failures and actual missed regressions after rollout. Do not claim savings until measured.
