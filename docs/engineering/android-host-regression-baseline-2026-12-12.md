# Android host regression baseline — 12 December 2026

## 27 December 2026: all historical assertion failures retired

The exact #644 candidate and the fresh integrated `main-build-testing` push at
`0702e8122c7ea2a888f49939f021461ceab5a81d` have identical application-test
identities and outcomes: **5,766 distinct tests, 5,752 passed, 14 existing skips,
zero failures or errors**. The five separate build-logic tests are excluded
from that minimum. Evidence: [candidate host artifact](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/52053470528/artifacts/17954065737)
and [integrated host artifact](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/52055777447/artifacts/17954521714).

The manifest now explicitly declares `# failure-count: 0` and a minimum of
5,766 app cases. The checker requires the count to equal the raw and distinct
failure identities, rejects missing/invalid declarations, and reconciles the
genuine Gradle outcome marker with actual JUnit assertion failures. Every
assertion failure is now a regression, and the 14 measured skip identities,
completeness, duplicate, error and execution safeguards remain intact.
The 12 December history below remains evidence of why the baseline mechanism
was introduced, not the current allowlist.

## Why this baseline exists

The Android host regression suite on `main-build-testing` currently has 17 known failures across AutoSync, downloads, subtitle persistence, player runtime state and Newznab. Treating every pull request as failing until all unrelated baseline issues are repaired prevents independent, safe changes from being validated and integrated.

## Evidence

- Exact base commit: `3db074564f7a1572ed69b939208dbbafe5fb6bb7`.
- Baseline run: 4,946 tests, 17 failures.
- HDR selector PR #299 on the same base: 4,946 tests, 17 failures.
- Failure-name set comparison: 17 identical failures; zero baseline-only and zero PR-only failures.

The allowlist in `scripts/tests/known-host-test-failures.txt` records those exact test identities.

## Gate behavior

The Gradle host-test task still runs in full. Its non-zero exit is allowed to proceed only so the JUnit XML can be inspected. The follow-up checker then:

1. Requires complete test reports (at least 4,946 test cases, matching the complete baseline run).
2. Requires the Gradle log to show a completed test run or the explicit JUnit test-failure result; compilation/setup failures remain hard failures.
3. Accepts only the exact known baseline failure identities.
4. Fails on every new failure.
5. Reports baseline tests that have recovered.

The baseline checker has a self-test for both an allowed known failure and a newly introduced failure. The known-failure list is not a permanent suppression: remove entries as the corresponding fixes land, and update the baseline only after an exact-base comparison.

## Safety boundary

This policy does not skip tests, mark the Gradle task successful, ignore build errors, or permit unknown failures. It changes only how the workflow classifies the already verified 17 baseline failures. All other diagnostics and uploaded JUnit reports remain intact.
