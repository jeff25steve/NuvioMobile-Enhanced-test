# Seek Preview Hardware Refinement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add timestamp-validated Android Media3 hardware precision refinement after Nuvio's native Rust thumbnail appears, without blanking or replacing the native fallback on unsupported, stale, failed or slow captures.

**Architecture:** Keep the existing native feed and its long-GOP behavior unchanged. Add a separate, lazy Android-only Media3 1.11.1 capture player with request generations, same-GOP re-arming, timestamp-aware GL readback and verified-SDR/hardware-only admission. Integrate it in the common seek-preview controller with a 160 ms latest-target debounce, exact release capture, bounded lifetime and a strict rule that only a validated precision frame may replace the native image.

**Tech Stack:** Kotlin Multiplatform common code, Android Kotlin, Compose ImageBitmap, AndroidX Media3 1.11.1 custom AAR family, ExoPlayer, MediaCodec, Media3 Effects/GL readback, kotlinx.coroutines, existing Android host tests.

**Spec:** `docs/superpowers/specs/2026-12-18-seek-preview-hardware-refinement-design.md` (the approved design from branch `design/seek-preview-hardware-refinement-20261218`; preserve its content in this implementation branch).

## Global Constraints

- Implementation base is PR #375 head `35633f6eedae55daded657c36f5168b6cf8c2c32`; keep PR #375's preceding-keyframe fallback and all its tests unchanged.
- Android phones/tablets only for precision refinement; iOS actual must return no precision source and existing iOS thumbnail behavior remains unchanged.
- Reuse the repository's existing Media3 1.11.1 custom AARs; do not add dependencies, new AAR modules, FrameExtractor, or a Media3 version upgrade.
- Keep the existing Rust thumbnail feed as the immediate first image and fallback. Never clear or replace it for a pending, stale, unsupported, failed, cancelled or timed-out precision request.
- Do not change the main playback player, playback renderer, playback data source, headers, DRM support, stream selection, subtitles, audio, downloads, native Rust decoding/parsers/JNI, HDR/Dolby Vision processing, or iOS actuals.
- Precision admission fails closed: require explicit SDR signalling, reject Dolby Vision/HDR/unknown colour metadata and DRM, and do not fall back to software decoding.
- Exact precision requests use `SeekParameters.EXACT`; scrubbing fractional tolerances remain unset. Scrubbing mode is enabled only during the interactive precision drag and disabled before the final exact release seek, cancellation, failure, disposal or idle release.
- At most one active precision capture and one latest target; use the existing 320 px preview size and 4-second precision response bound. Keep all existing cache and resource limits; the precision cache is a single latest-frame entry, not an unbounded second cache.
- No performance improvement is claimed without comparable physical-device measurements. A regression in first-image latency, playback, colour, memory, cancellation or resource bounds blocks rollout.

## Review Focus

1. **Unknown or partially populated colour metadata:** no precision replacement; keep native frame. Pin with tests for null colour info, unknown transfer, HDR static metadata and ambiguous codecs.
2. **Repeated forward/backward seeks inside one GOP:** capture each latest request without relying on `onPositionReset`. Pin with generation re-arm tests for same-GOP requests.
3. **Late GL callbacks and cancellation races:** an old generation or old presentation timestamp cannot satisfy a newer target. Pin generation, PTS and disposed-source tests.
4. **High/variable frame rate and unknown frame rate:** use the specified bounded timestamp tolerance without overflow or accidentally broadening the window. Pin 24/60 fps, unknown/non-finite rates and boundary PTS tests.
5. **No usable hardware decoder, DRM, unsupported containers or GL errors:** fail closed and retain the native frame; release pending futures/textures and do not leak the worker. Pin hardware-filter, admission, timeout and cleanup tests where test doubles permit.

---

### Task 1: Common Precision Contract and Pure Policy

**Files:**
- Create: `docs/superpowers/specs/2026-12-18-seek-preview-hardware-refinement-design.md` (copy the approved design verbatim from the design branch).
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionPolicy.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewFrameSource.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionPolicyTest.kt`

**Interfaces:**
- `SeekPreviewPrecisionFrame(presentationTimeUs: Long, bitmap: ImageBitmap)`.
- `SeekPreviewPrecisionSource.setScrubbingModeEnabled(enabled: Boolean)`, `frameAt(positionMs: Long, maxWidthPx: Int, requestGeneration: Long): SeekPreviewPrecisionFrame`, `cancel()`, and `close()`.
- `expect openSeekPreviewPrecisionSource(url: String, headers: Map<String, String>): SeekPreviewPrecisionSource?`.
- Pure policy helpers: `seekPreviewPrecisionToleranceUs(frameRate: Float?): Long`, `isSeekPreviewPrecisionTimestampUsUsable(presentationTimeUs: Long, requestedPositionMs: Long, toleranceUs: Long): Boolean`, `isSeekPreviewPrecisionFormatEligible(...): Boolean`, and `canPublishSeekPreviewPrecisionResult(generation: Long, currentGeneration: Long, disposed: Boolean): Boolean`.
- Unknown frame rate uses 250,000 µs. Known frame rate uses `max(50,000 µs, 1.5 × frame duration)`, capped at 250,000 µs. Accept no more than 1,000 µs before target for timestamp rounding and no more than the computed tolerance after target.

- [x] **Step 1: Write failing tests** for tolerance bounds, non-finite/unknown frame rates, negative/overflow timestamps, the 1 ms early rounding allowance, the after-target window, fail-closed format admission and stale/disposed request generations.
- [ ] **Step 2: Run the focused Android host test** and verify the new policy tests fail for missing behavior.
- [x] **Step 3: Add the common precision result/source contract and pure policy helpers** without changing the existing fallback source contract.
- [x] **Step 4: Add the iOS actual** returning `null`; the existing iOS bridge and native preview path are untouched.
- [ ] **Step 5: Run the focused host test** and verify the policy cases pass.

### Task 2: Isolated Android Media3 Precision Worker

**Files:**
- Create: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionSource.android.kt` (the existing fallback grabber remains unchanged).
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionLifecycleTest.kt` (not yet implemented; see execution status).
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionPolicyTest.kt` (Android decoder-admission helper cases, if those helpers require Android-facing adapters).

**Interfaces:**
- Implement `actual openSeekPreviewPrecisionSource` with a separate precision-only ExoPlayer; do not change the existing `ExoSeekPreviewFrameSource` / `ExoFrameGrabber` fallback behavior.
- Every capture carries `requestGeneration`, target timestamp, acceptance window and its own completion future. The GL frame reader must match the renderer-approved raw PTS ticket and current generation before readback/publication.
- The custom renderer uses an atomic active generation and captured generation. Re-arm it for every request, including same-GOP seeks where Media3 skips `onPositionReset`; stop rendering only after a timestamp-validated frame is read back.
- Use a MediaCodec selector that retains only `hardwareAccelerated && !softwareOnly` decoders. No hardware candidate means precision unavailable, not software fallback.
- Accept only explicit SDR `Format.colorInfo`, reject Dolby Vision sample MIME/codecs, HDR static metadata, missing/unknown colour signalling and DRM. Do not modify the existing fallback's HDR conversion.
- Propagate the GL `presentationTimeUs` and normalize using the output-stream offset associated with the renderer-approved frame. Always return the input texture to the effect pipeline, including cancellation/error paths.

- [ ] **Step 1: Add failing lifecycle/policy tests** for a request being re-armed with a new generation, a stale generation being rejected, and an unavailable/closed source refusing readback.
- [ ] **Step 2: Run the focused tests** and confirm they fail before implementation.
- [x] **Step 3: Implement the Android-only precision worker** using the same OkHttp data-source/header setup and existing custom AARs, `SeekParameters.EXACT`, default 1.11.1 `ScrubbingModeParameters`, hardware-only codec selection and PTS-correlated GL readback.
- [ ] **Step 4: Verify lifecycle handling** for timeout, player error, unsupported format, cancellation during GL readback, replacement request, source close and dispose. A failed refinement must leave the native image untouched.
- [ ] **Step 5: Run the focused tests** and verify all policy/lifecycle tests pass.

### Task 3: Controller Scheduling and Safe Publication

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewController.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionSchedulingTest.kt`
- Test: existing `SeekPreviewCacheTest.kt`, `SeekPreviewSchedulingTest.kt`, and `SeekPreviewLifecycleTest.kt` (preserve existing assertions).

**Interfaces:**
- Add one lazy precision source, a monotonically increasing request generation, one precision job, one 160 ms debounce, a single latest-result cache keyed by actual `presentationTimeUs`, and an idle-release job.
- Start precision only for native-feed requests when the current preview is absent or farther than 2,000 ms from the latest target. A native frame within 2,000 ms suppresses precision work; a distant native frame remains visible while precision is pending.
- New scrub targets cancel/supersede older work. The 160 ms debounce must submit only the latest target. Scrub release must turn scrubbing mode off before submitting one immediate final exact request.
- Publish only a current-generation frame that passes the PTS policy. Set `frame.positionMs` from the decoded PTS, not the requested timestamp. Keep the native image on every non-success path.
- Reuse the existing preview width and 4-second timeout. Retain the precision worker only under the controller's existing 30-second idle policy; close it on idle, source replacement and dispose. No prefetch of exact precision frames.

- [ ] **Step 1: Write failing scheduling tests** for near-native-frame skip, distant/no-frame precision admission, 160 ms latest-target coalescing, immediate final request after disabling scrub mode, stale-result rejection and native-fallback retention on failure.
- [ ] **Step 2: Run focused host tests** and verify the new scheduling tests fail before implementation.
- [x] **Step 3: Integrate the precision worker** only in the native-feed path; leave the fallback-only `SeekPreviewFrameSource` flow unchanged.
- [ ] **Step 4: Add cancellation/idle/disposal cleanup** and verify the precision cache remains a single bounded entry.
- [ ] **Step 5: Run all seek-preview host tests** and confirm the existing PR #375 long-GOP tests still pass unchanged.

### Task 4: Exact-Head Verification and Handoff

**Files:**
- Modify: `docs/superpowers/specs/2026-12-18-seek-preview-hardware-refinement-design.md` (implementation status and exact validation evidence only).
- Modify: PR description with tested scope, fallback invariant and limitations.

- [x] **Step 1: Inspect the generated diff** against PR #375; the diff is limited to preview worker/controller/contracts/tests/docs, with no native thumbnail, main playback, HDR/Dolby Vision fallback, dependency or AAR edits.
- [ ] **Step 2: Run the repository's Android host regression and Full Debug workflows** on the exact final head; require zero new host baseline failures and a successful APK build.
- [ ] **Step 3: Run the existing Media3 patch/AAR validation workflows** only if the diff touches those paths (it should not).
- [ ] **Step 4: Verify PR metadata and tests** and open the implementation PR against `fix/seek-preview-keyframe-fallback-20261218`; retarget it to `main-build-testing` only after PR #375 merges.
- [ ] **Step 5: Report physical-device validation separately.** Compare 1080p/4K SDR H.264/HEVC, B-frames, VFR/HFR and realistic HTTP sources on the same Android devices. Do not claim a performance win or release readiness until latency, timestamp error, CPU/GPU, memory, decoder lifetime and battery are measured.


## Execution Status — 18 December 2026

- Implementation branch: `feature/seek-preview-hardware-refinement-20261218`.
- Parent: exact PR #375 head `35633f6eedae55daded657c36f5168b6cf8c2c32`; #375 remains unchanged and open.
- The common precision contract/policy, separate Android-only Media3 source, iOS null actual, controller scheduling, and pure policy tests are authored.
- The existing `SeekPreviewFrameSource.android.kt` fallback implementation and PR #375's long-GOP correction are unchanged.
- The feature branch is a single commit directly atop PR #375's exact head; the implementation PR is #376.
- Focused Android Gradle tests and full repository workflows have **not** been run from this connector-only workspace. Do not mark the remaining test steps complete or infer a build pass; normal PR CI must validate the exact head.
- The host suite has not yet verified the four-second timeout, cancellation during GL readback, lifecycle cleanup, 160 ms coalescing or final-release seek end-to-end. Pure policy coverage does test PTS bounds, SDR/DV/HDR/DRM admission, current-generation publication, native-distance admission and renderer output draining.
- A feature request issue could not be created: GitHub Issues are disabled for this repository (the create-issue API returned HTTP 410). The repository's `CONTRIBUTING.md` provides an explicit fallback for this case: record the repository owner's approval in the PR description. The exact Android-only scope was explicitly approved in this conversation.
- No physical-device measurements or performance improvement are claimed. Device validation remains required before rollout.
