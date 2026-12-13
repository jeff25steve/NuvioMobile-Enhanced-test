# Profile Background Image Hydration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: use the superpowers test-driven-development workflow and verify each task before continuing.

**Goal:** Keep profile-scoped theme image file checks off the profile-switch caller thread and prevent stale reads from crossing profile or save/clear boundaries.

**Architecture:** Keep ThemeSettingsRepository.loadFromDisk() synchronous for settings that touch native UI, locale, and Liquid Glass. Schedule the two background-image metadata lookups independently on Dispatchers.IO, using explicit profile indices and independent atomic generation tokens.

**Tech Stack:** Kotlin Multiplatform, kotlinx.coroutines 1.11.0, kotlinx.atomicfu 0.32.1, Android SharedPreferences/files, iOS Foundation file APIs.

**Spec:** docs/superpowers/specs/2026-12-13-profile-background-image-hydration.md

## Global Constraints

- Integration target is main-build-testing; do not force-push or rewrite history.
- Do not change dependency versions.
- Keep native tab-bar, locale, theme, migration, and Liquid Glass side effects on the existing caller path.
- Never publish a remote/non-file background URI.
- Profile-specific reads must use the captured profile index, not the current active profile on an IO worker.
- Do not claim a device latency benchmark without device measurements.

## Review Focus

- Rapid A → B → A profile changes: only the latest generation may publish.
- Save/clear while an older read is in flight: the save/clear result must remain authoritative.
- Saving for a non-active profile: it must not mutate active preview state.
- Missing, invalid, or oversized files: the stored URI remains null.
- Account reset: both pending reads must be invalidated before a previous result can publish.

---

### Task 1: Prove generation invalidation

**Files:**
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/ThemeBackgroundImageLoadGeneration.kt
- Test: composeApp/src/commonTest/kotlin/com/nuvio/app/features/settings/ThemeBackgroundImageLoadGenerationTest.kt

- [x] Add tests for a newer read superseding an older generation and reset invalidation.
- [ ] Verify the new tests pass in the common test target.

### Task 2: Make file lookups profile-explicit and asynchronous

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorage.kt
- Modify: composeApp/src/androidMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorage.android.kt
- Modify: composeApp/src/iosMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorage.ios.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsRepository.kt

- [x] Add profile-index overloads while preserving existing no-argument callers.
- [x] Load each image URI independently on Dispatchers.IO.
- [x] Invalidate each pending job on a new profile load, local-state reset, or matching save/clear publish.
- [x] Preserve synchronous native/UI setting hydration, legacy remote-URL cleanup, and clearing old-profile URIs before scheduling reads.

### Task 3: Cover actual storage and repository behavior

**Files:**
- Modify: composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/ThemeSettingsRepositoryTest.kt
- Modify: composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorageTest.kt

- [x] Add Android host coverage for both image URIs hydrating after a profile reload.
- [x] Add Android host coverage for explicit profile-index lookups.
- [x] Keep existing save/clear and other-profile preview tests intact.

### Task 4: Review and validate

- [x] Inspect the full diff for profile data leakage, stale-result races, coroutine cancellation and platform parity.
- [ ] Run the targeted Android host tests and relevant common tests.
- [ ] Open a focused PR against main-build-testing; review its latest-head checks before making any further changes.
- [ ] Obtain before/after measurements on an Android phone/tablet before claiming a quantified profile-switch latency improvement.
