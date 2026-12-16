# Unblock Kotlin/Native iOS Simulator Tests and Preserve Toolchain Cache

**Goal:** Make the common test suite discoverable by Kotlin/Native's iOS simulator test runner and avoid repeating expensive Kotlin/Native toolchain downloads after unrelated test failures.

**Implementation:**
- Rename the common test whose backtick name contains a comma; Kotlin/Native rejects that character when generating native test names.
- Split the Kotlin/Native cache into explicit restore and save steps; run the save step with `if: always()` after a successful restore so downloaded toolchain files are retained even when a test fails.
- Keep the existing cache key and restore prefixes unchanged, and save only when there was no exact cache hit.
- Trigger the iOS workflow for pull requests that touch common/iOS sources, default PR validation to Debug with a 120-minute timeout, and retain Release defaults for pushes and manual dispatch.
- Populate `CFBundleVersion` from the existing `CURRENT_PROJECT_VERSION` xcconfig value so the iOS test host and unsigned IPA have valid bundle version metadata.
- Correct the app test host executable path, register the SubtitleTests testable in the shared Xcode scheme, and repair the Swift/Metal compile blockers found in the iOS host sources.
- Run native XCTest after the Kotlin/Native simulator suite; skip only the Kotlin/Native suite for PRs that do not change KMP sources/build configuration.

**Verification:**
- Run the iOS simulator regression task and confirm it advances beyond test-name generation.
- Run native iOS unit tests and Debug IPA packaging.
- Run Android host regression and APK build checks to ensure the shared test rename has no regression.
