# PR Affected-Test Selection — Shadow Trial

**Started:** 2026-12-13  
**Tool:** [chrisjenx/kt-affected](https://github.com/chrisjenx/kt-affected)  
**Action commit:** `cd95bb9fb07e7e1d2eac35b6689b410b35c5b0f6`  
**CLI release:** `v0.7.0`  
**Mode:** Informational only; never merge-blocking.

## Purpose

Nuvio has a large Kotlin Multiplatform source tree. We are trialling declaration-level test-impact analysis to see whether it can identify a useful subset of JVM/host test classes for a change more accurately than manually maintained file/path rules.

The selector is optional. Before checkout or tool installation, the workflow uses the read-only GitHub PR files API to decide whether the change can benefit from Kotlin test-impact analysis. It proceeds for changes under any module `src/` tree, Kotlin/Java/Kotlin-DSL/Gradle source files, test fixtures, native/build-logic directories, and Gradle/build configuration. This also covers new modules and source sets without needing to add each module name to the gate. Changes to the shadow workflow itself exercise the selector. Documentation-only, other CI-only and unrelated changes skip selector setup.

At 3,000 reported changes or more the selector runs without fetching the file list. If the API lookup fails, returns malformed/incomplete data, or reaches its 3,000-file response limit, the shadow analysis runs fail-open. Manual workflow dispatch also runs the selector. Top-level workflow path filters are intentionally avoided so the shadow workflow check itself is not left pending on filtered PRs.

## Safety boundary

- The action is pinned to the immutable Git commit for release `v0.7.0`; it is not referenced by a moving branch or tag.
- The CLI version is separately pinned to `v0.7.0`; the release installer verifies the downloaded archive against the published `SHA256SUMS`.
- For relevant PRs, the analysis checks out two commits of history at the exact PR head. If the event base is missing, it fetches that exact commit at depth one. The pinned CLI compares the explicit base directly to the working tree. Manual runs keep full history for merge-base discovery.
- Analysis failures are non-blocking and reported as unavailable shadow output; scope-check failures run analysis rather than skipping it.
- The workflow does not invoke Gradle and never runs, suppresses, or replaces required tests.
- Existing Android host regression tests, their baseline gate, Android distribution builds, Media3 patch qualification and scheduled/integration-branch benchmark coverage remain authoritative.

## Known limitations and published evidence

The upstream project describes itself as early 0.x software. Its November 2026 v0.7.0 accuracy report replays 586 pull requests from one production KMP application. It reports that the selector would have included 99 of 103 diff-caused failing test cases (96%) while selecting 14.4% of the full test time. It still missed four failures. The project documents that the remaining misses included integration tests configured as direct-only.

Its documentation also notes compatibility constraints: tests must use JUnit Platform; most Android device tests are not covered; tests from `buildSrc` and included builds are unsupported. Reflection, dynamic dispatch, external processes and test fixture/state assumptions can complicate static test impact analysis.

These upstream results are promising but are not independent validation of Nuvio's source graph or test conventions.

References:
- [v0.7.0 release](https://github.com/chrisjenx/kt-affected/releases/tag/v0.7.0)
- [Accuracy and failure analysis](https://github.com/chrisjenx/kt-affected/blob/v0.7.0/docs/accuracy.md)
- [CI integration and fail-open guidance](https://github.com/chrisjenx/kt-affected/blob/v0.7.0/docs/ci.md)
- [GitHub Actions workflow path-filter behavior](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax)

## Trial procedure

For each completed PR where the workflow produces a plan:

1. Download the raw `kt-affected-shadow-plan-pr-*` artifact. The artifact name identifies the PR, exact head SHA, workflow run and attempt; the job summary records the base SHA, pinned selector version/commit, changed-file count, proposed test classes and proposed Gradle tasks.
2. Compare the proposal with the validation tasks that actually ran.
3. Compare selected tests with the actual test failures and the changed declarations/behavior involved. A failure only counts as a selector miss when the PR diff caused it and the missed test was a valid detector of that failure.
4. Record false positives, missed failures, unsupported source sets, empty plans and fail-open reasons. Record scope-gate skips separately so they are not mistaken for selector results.
5. Keep the raw plan and its workflow run as one observation. A rerun is a distinct observation, not an overwrite of the earlier evidence.

Do not infer safety from a successful selector exit or from a small plan alone.

## Promotion criteria

Do not allow this tool to narrow required CI until a maintainer-reviewed Nuvio replay covers a meaningful set of real PRs, including playback/networking, common UI, shared source sets, build logic, DI/reflection, Media3 integration, fixtures, and tests. The review must account for every observed selector miss and must confirm conservative fallback for unsupported/unknown inputs.

Even after a successful replay, retain broad/nightly regression execution and a manual full-validation override. Any promotion must be a separate reviewed change with explicit test-policy approval.
