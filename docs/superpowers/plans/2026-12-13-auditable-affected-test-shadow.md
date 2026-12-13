# Efficient Affected-Test Shadow Analysis — Implementation Plan

**Date:** 2026-12-13  
**Branch:** `ci/auditable-affected-test-shadow-20261213`

## Scope

1. Extend the existing workflow contract tests to require a pre-checkout changed-files gate, fail-open handling, relevant source/build-graph coverage, and a single selector invocation.
2. Add the read-only PR-files API gate at the start of the existing shadow job. Keep it ahead of checkout, cache restore and tool installation; do not use workflow-level path filters.
3. Keep the selector pinned, run it once for any module `src/` tree, `testFixtures/`, Kotlin/Java/Kotlin-DSL/Gradle file, native/build-logic or Gradle build input, and upload the unchanged JSON plan with PR/head/run/attempt in the artifact name. Include the same identity and proposal counts in the job summary.
4. Remove the report-builder helper and its unit/compile-test plumbing. Update the trial procedure to describe when analysis is skipped and how the raw plan remains attributable.
5. Run the existing planner and workflow contract suites and let the PR CI contract workflow lint and parse the changed workflow.

## Verification

- `python3 scripts/tests/test-pr-validation-plan.py`
- `python3 scripts/tests/test-pr-validation-workflows.py`
- `python3 scripts/tests/test-media3-build-pipeline-contract.sh`
- Python compile check for the unchanged trusted planner.
- CI actionlint and YAML parsing of the changed workflow.
- Confirm a docs/CI-only change skips checkout, cache restore, selector source clone, install, analysis and artifact upload.
- Confirm API failure, incomplete file listing, or a 3,000-file response fails open to analysis.
- Confirm the trusted validation planner and all existing required lanes are byte-for-byte unchanged.

## Non-goals

Do not promote `kt-affected` to required test selection, change planner lane selection, add dependencies, add a new helper script, change branch protection, or modify app behavior.
