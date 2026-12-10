# Unblock Kotlin/Native iOS Simulator Tests and Preserve Toolchain Cache

**Goal:** Make the common test suite discoverable by Kotlin/Native's iOS simulator test runner and avoid repeating expensive Kotlin/Native toolchain downloads after unrelated test failures.

**Implementation:**
- Rename the common test whose backtick name contains a comma; Kotlin/Native rejects that character when generating native test names.
- Set `save-always: true` on the existing `~/.konan` cache so the downloaded Kotlin/Native toolchain is retained even when a test fails.
- Keep the existing cache key and restore prefixes unchanged.

**Verification:**
- Run the iOS simulator regression task and confirm it advances beyond test-name generation.
- Run native iOS unit tests and Debug IPA packaging.
- Run Android host regression and APK build checks to ensure the shared test rename has no regression.
