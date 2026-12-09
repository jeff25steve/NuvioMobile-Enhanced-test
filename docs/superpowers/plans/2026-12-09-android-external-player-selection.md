# Android External Player Selection Implementation Plan

> **For agentic workers:** Execute inline with Superpowers and verify each task before completion.

**Goal:** Add a privacy-scoped Android installed-player picker and ensure the selected player is actually targeted.

**Architecture:** Keep the existing common player contract. Implement discovery and explicit package targeting in the Android actual, with small pure helpers for deterministic tests. Declare only the ACTION_VIEW signatures required by supported video URI/MIME combinations.

**Tech Stack:** Kotlin, Android SDK (compileSdk 37, targetSdk 36, minSdk 24), Jetpack Compose, Robolectric 4.16.

**Spec:** `docs/superpowers/specs/2026-12-09-android-external-player-selection-design.md`

## Global Constraints
- Do not add QUERY_ALL_PACKAGES or runtime dependencies.
- Keep the system-default option.
- Do not change iOS behavior or playback extras.
- A selected app must not silently fall back to another app.
- MIME types in Android intent filters must be lowercase.

## Review Focus
- A selected package is uninstalled or no longer handles the stream: return NoPlayerAvailable, not an implicit chooser.
- HTTP sources must be discoverable as well as HTTPS.
- HLS and DASH streams use application MIME types, not video/*; HLS supports both canonical and legacy MIME aliases.
- Duplicate activities from one package must yield one picker row.
- The app must not list itself as an external player.

---

### Task 1: Pure discovery and MIME helpers

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/ExternalPlayerPlatform.android.kt`
- Create: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/ExternalPlayerDiscoveryTest.kt`

**Interfaces:**
- `VideoPlayerCandidate(packageName: String, label: String?)`
- `externalPlayerApps(ownPackage: String, candidates: Iterable<VideoPlayerCandidate>): List<ExternalPlayerApp>`
- `externalPlayerPackageName(playerId: String?): String?`
- `externalVideoMimeType(url: String): String`

- [ ] Write tests for own-package exclusion, blank package exclusion, package deduplication, stable case-insensitive sorting, blank-label fallback, package ID parsing, and lowercase HLS/DASH MIME types.
- [ ] Verify the tests fail for the expected assertions before implementing the helpers.
- [ ] Implement the minimal pure helpers and rerun the host tests.

### Task 2: Android package discovery and explicit selection

**Files:**
- Modify: `androidApp/src/main/AndroidManifest.xml`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/ExternalPlayerPlatform.android.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/PlaybackPlayerSettings.kt`

- [ ] Add narrow ACTION_VIEW query signatures for HTTPS/HTTP video/* and HLS/DASH, content video/*, and RTSP video/*.
- [ ] Probe those matching URI/MIME combinations and pass ResolveInfo labels through the pure candidate helper.
- [ ] Use ResolveInfoFlags on API 33+ and the int overload below API 33.
- [ ] Prefer the canonical IANA HLS MIME type, with a selected-package-only retry using the legacy alias.
- [ ] Explicitly target the selected package; return NoPlayerAvailable/Failed when the selected package cannot resolve the current intent rather than falling back.
- [ ] Show the app-selection row on Android when external playback is enabled, and avoid re-querying PackageManager on every recomposition.
- [ ] Run Android host tests and inspect the complete diff.

### Task 3: Verification and review

**Files:** No additional files unless review identifies a defect.

- [ ] Run the complete Android host regression suite.
- [ ] Open a focused draft PR; use the PR CI results for full Debug APK and startup benchmark validation.
- [ ] Review actual CI logs and address failures while continuing independent review work.
- [ ] Keep the PR draft until a physical-device smoke test confirms selection and fallback behavior; do not claim that CI proves compatibility with every third-party player.
