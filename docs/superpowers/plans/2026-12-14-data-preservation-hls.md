# Data Preservation and HLS Compliance Implementation Plan

> **For agentic workers:** Execute as one isolated branch. Preserve existing storage formats and playback behavior.

**Goal:** Prevent transient/unreadable Android Keystore data from being destructively discarded and make injected HLS initialization maps protocol-version compliant.

**Architecture:** Preserve encrypted preference bytes on every decryption failure; callers may report an unavailable value, but recovery remains possible. When inserting `EXT-X-MAP`, ensure the media playlist declares protocol version 6 or higher without lowering an existing version.

**Tech Stack:** Kotlin, Android Keystore, Robolectric host tests, AndroidX Media3 1.11.1.

**Spec:** Investigation findings recorded in the 2026-12-14 Nuvio engineering conversation.

## Global Constraints
- Android phones/tablets only.
- No dependency or Gradle upgrades.
- Do not change encryption format or key alias.
- Preserve existing HLS rewrite eligibility and fail-open behavior.
- Do not change unrelated player/networking behavior.

## Review Focus
- Malformed ciphertext remains stored and does not become an automatic credential deletion.
- Valid ciphertext still decrypts.
- Versionless and older HLS media playlists gain version 6.
- Existing versions greater than 6 remain unchanged.
- Rewritten playlists preserve tag ordering and segment URIs.

### Task 1: Preserve encrypted values on decryption failure

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/servers/ServerStorage.android.kt`
- Create: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/downloads/ServerStoragePreservationTest.kt`

**Test-first behavior:** `unreadableEncryptedValueIsPreservedForRecovery` asserts read returns null while the original preference value remains byte-for-byte unchanged. `validEncryptedValueStillRoundTrips` protects successful decryption.

### Task 2: Make EXT-X-MAP insertion protocol compliant

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/HlsParameterSetInit.kt`
- Modify: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/HlsParameterSetInitTest.kt`

**Test-first behavior:** versionless playlist gains `#EXT-X-VERSION:6`; an existing version 9 remains 9. The version tag is inserted before `EXT-X-MAP`, which remains before the first `EXTINF`.

## Explicitly deferred pending a safe coordinator/test design
- Profile-switch async hydration: callbacks mix UI-state publication, persistence, caches, and storage loads. Moving the entire callback list to IO would violate main-thread state ownership; introduce a generation-guarded coordinator with per-repository suspend hydration and a profile-switch Macrobenchmark as a separately reviewed change.
- Player MIME single-resolution: source MIME is used before MediaItem preparation for ClearKey/HLS rejection, while the final MediaItem includes subtitles and separate player keys. Consolidation needs to preserve those distinct lifecycles; do not cache negative content-provider reads indefinitely.
- Watched/download malformed-payload preservation: requires typed decode outcomes and a write-blocking state so later mutations cannot overwrite corrupt originals. Reuse Library's established corrupt-payload preservation semantics rather than merely returning empty lists.
