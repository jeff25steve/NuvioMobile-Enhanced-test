# Auditable Affected-Test Shadow Reports — Design

**Date:** 2026-12-13  
**Target branch:** `main-build-testing`  
**Status:** Approved implementation direction under the maintainer's request to improve PR #317.

## Intent

Make the `kt-affected v0.7.0` shadow experiment introduced by PR #317 independently reproducible and auditable. The current workflow uploads the raw selector JSON but does not bind it to the exact PR base/head, workflow run attempt, or pinned selector identity. That falls short of the trial procedure's own evidence requirements.

## Approaches

1. **Keep the raw plan artifact and rely on the Actions UI.** Rejected because workflow context is not embedded in the downloaded artifact and reruns/head changes become ambiguous.
2. **Add a versioned identity envelope around the unchanged selector JSON.** Selected. It preserves the raw proposal, records exact immutable inputs, and remains a reporting-only change.
3. **Promote affected-test output into required test selection.** Rejected because the existing trial explicitly prohibits using the early 0.x selector to skip required tests.

## Design

- Keep the existing pinned selector source commit and CLI version unchanged.
- Wrap successful selector JSON in schema version 1 with PR number, base SHA, head SHA, workflow SHA, run ID, run attempt, selector name/version/commit, Gradle arguments, and the original proposal.
- Name artifacts using PR number, exact head SHA, run ID and attempt. Key the incremental graph cache to the exact PR head rather than the synthetic merge SHA.
- Print the identity fields and proposal counts in the job summary.
- If report generation or artifact upload fails, keep the shadow job non-blocking; the existing required validation lanes remain unchanged.
- Validate report construction with standard-library unit tests and the CI workflow contract suite.

## Safety boundaries

No required tests are skipped, narrowed, replaced, or reclassified. No build/test lane selection, merge policy, app code, dependencies, selector version, or selector commit changes.
