# Efficient Affected-Test Shadow Analysis — Design

**Date:** 2026-12-13  
**Target branch:** `main-build-testing`  
**Status:** Approved by the repository owner in the 13 December 2026 conversation.

## Intent

Improve the efficiency of the `kt-affected v0.7.0` shadow experiment introduced by PR #317. Preserve the same optional analysis for relevant Kotlin/build-graph changes while avoiding its checkout, cache restore, external source clone and installation for documentation-only, CI-only and unrelated changes. The required validation planner and all required test gates must remain unchanged.

## Approaches

1. **Filter the workflow with top-level `pull_request.paths`.** Rejected because GitHub documents that a workflow skipped by path filtering can leave its check pending, potentially blocking a PR when that check is required.
2. **Add a lightweight changed-files gate as the first step of the existing job.** Selected. It uses the read-only PR files API before checkout and returns immediately for irrelevant changes without changing the workflow/job check itself.
3. **Run the selector on every PR.** Rejected because it spends runner time and downloads the selector tool when no Kotlin test-impact analysis is useful.

## Design

- Keep the selector pinned to the existing immutable source commit and CLI release.
- Inspect the complete PR changed-file list using the GitHub API before checkout or cache restoration.
- Run the optional selector for changes under any module `src/` tree, `testFixtures/`, Kotlin/Java/Kotlin-DSL/Gradle files, native/build-logic directories, or Gradle/build configuration. This intentionally covers future modules without maintaining a module-name allowlist.
- Skip all later setup and selector steps for docs-only, CI-only and unrelated changes.
- If the API call fails, the response is malformed/incomplete, or the 3,000-file API limit is reached, fail open and run the shadow analysis. Manual dispatch also bypasses the scope gate.
- Run `kt-affected select` once and retain the original JSON proposal. Bind it to the PR/head/run/attempt through the artifact name and the Actions job summary; do not add a report-builder layer.
- Keep this experiment informational only. It never runs, suppresses, replaces or gates required tests.

## Safety boundaries

No changes to #317's trusted classifier, validation-lane decisions, required check policy, Android builds, host regression tests, Media3 qualification, application code, or product behavior. A scope lookup failure may waste optional CI time, but must never cause the experiment to be skipped on uncertain input.
