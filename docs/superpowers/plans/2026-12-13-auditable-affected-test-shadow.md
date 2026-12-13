# Implementation Plan: Auditable Affected-Test Shadow Reports

**Date:** 2026-12-13  
**Branch:** `ci/auditable-affected-test-shadow-20261213`

## Scope

1. Add unit tests for the identity envelope and invalid/missing metadata.
2. Implement a standard-library report builder that validates full SHA identities and positive PR/run identifiers.
3. Update the shadow workflow to bind artifacts and cache keys to the exact PR head, record base/head/workflow SHAs and run attempt, and upload the versioned report.
4. Extend workflow contract validation and CI contract execution.
5. Update the trial procedure with the report schema and replay instructions.

## Verification

- Run `python3 scripts/tests/test-pr-validation-shadow-report.py`.
- Run `python3 scripts/tests/test-pr-validation-workflows.py`.
- Run `python3 scripts/tests/test-pr-validation-plan.py`.
- Run `python3 -m py_compile scripts/ci/build-affected-test-shadow-report.py`.
- Parse changed workflow YAML and run actionlint in CI.
- Confirm the shadow selector remains non-blocking and the workflow never invokes Gradle or gates required validation.

## Non-goals

Do not promote `kt-affected` from shadow mode, change planner lane selection, alter required checks, or modify app behavior.
