# Seek preview: native-immediate, hardware-precise refinement

**Date:** 18 December 2026  
**Base:** `main-build-testing` at `3741a8297a0e9543a47110f4f7436b79507c7ffc`  
**Status:** Implementation approved by repository owner; implementation PR validation pending  
**Related regression fix:** PR #375 (must remain separate and unchanged)

## Intent

Restore and improve responsive seek previews on long-GOP media without ever blanking a usable preview while a better frame is being decoded. Keep the existing native Rust keyframe thumbnail as the fast first image, then use Nuvio's existing Android Media3/MediaCodec preview path to refine the frame to the requested presentation time when the source is eligible.

The design must preserve main playback, existing stream headers/network behaviour, the native HDR/Dolby Vision preview path, HLS fallback behaviour, and bounded resource use.

## Repository findings that drive the design

1. The native thumbnailer currently selects the keyframe at or before the requested time. `Source::packet` reads one keyframe packet and `Renderer::render` decodes that packet. The FFmpeg wrapper in `native/thumbs/src/decode.rs` calls `avcodec_flush_buffers` for each packet, sends a null packet to drain, and receives one frame. It has no persistent sequential-GOP decode contract and does not return the decoded frame PTS.
2. The MP4 parser already walks `stsz`, `stsc`, `stts`, `ctts`, `cslg`, and sync-sample tables, but the public keyframe index retains only sync samples. A native GOP decoder would need a new decode-order sample index and exact PTS/DTS propagation.
3. The Matroska path is not a sequential packet index. It locates cue blocks and explicitly rejects laced video blocks. Extending it safely requires additional parser work.
4. `RangeReader` is designed for bounded byte-range reads and only retains its most recent read interval. A naive forward decode over network media could issue many independent range requests per GOP.
5. The native thumbnail renderer uses software FFmpeg decoders and decodes the coded frame before scaling the preview to its 320 px output. This may preserve useful native colour handling, but it is not automatically faster or more battery-efficient than the hardware-backed Android path for long 4K HEVC/AV1 GOPs.
6. Android already has a separate `ExoFrameGrabber` using Media3 1.11.1, `MediaCodecSelector.DEFAULT`, the existing OkHttp-backed data source, source headers, downscaling effects and a GL frame reader. The GL callback already receives `presentationTimeUs`, but currently discards it.
7. The existing grabber uses a symmetric 2-second seek tolerance and only re-arms its one-frame renderer gate on `onPositionReset`. Media3 scrubbing mode may coalesce seeks and reuse decoder/GOP state without that callback; the capture gate therefore needs an explicit per-request generation rather than relying on renderer reset events.
8. The controller currently treats the native feed and the fallback frame source as mutually exclusive. When a native feed is open, `request` returns after requesting the native thumbnail; a separate, lazily opened precision source is required to refine that image without blocking it.

These findings rule out making a new software GOP decoder the first production implementation. The recent `filmcraft-codecs` GOP cache is a valuable reference for later native work (decode-order indexing, PTS-keyed caching, open-GOP handling, cancellation and bounded eviction), not a dependency or a drop-in replacement.

## Chosen design

### 1. Preserve the native first image

- Keep the existing native feed and PR #375's long-GOP fallback behaviour.
- Continue showing the closest valid preceding native thumbnail immediately.
- Never clear the current image merely because it is distant from the requested position.
- Retain the existing two-second cache-hit threshold: a distant keyframe remains a visible fallback, but does not suppress precision work.
- Do not change the native Rust API or the main playback renderer in this phase.

### 2. Add a separate, lazy SDR precision worker

For a native-feed source, only start precision work when the best native image is more than two seconds from the latest requested position (or no native image has arrived yet). While the pointer moves, reset a 160 ms idle debounce and coalesce to the latest target. On release, submit one final exact refinement for the last requested position immediately.

- Reuse the existing Android `ExoFrameGrabber` architecture and Media3 1.11.1 custom AARs. Do not add a dependency, import `media3-inspector-frame`, upgrade Media3, or rebuild the AAR family.
- Keep this player separate from the main playback player. Do not seek, pause, reconfigure or otherwise mutate the main player.
- Configure `SeekParameters.EXACT` for precision requests. Keep Media3's fractional seek tolerance unset (null); snapping to a keyframe would defeat frame accuracy.
- Enable `ExoPlayer.setScrubbingModeEnabled(true)` only for the lifetime of an active scrub gesture, and disable it on release, cancellation, disposal and failure. Start from Media3 1.11.1's default `ScrubbingModeParameters`: exact seeks, coalescing, same-GOP forward-reset avoidance where compatible, and the platform's normal codec-flush safety decisions. Do not force flush skipping for incompatible formats.
- On release, disable scrubbing mode before issuing the final exact seek, so the final position uses the normal exact player seek parameters.
- Use Media3's seek coalescing so rapid pointer movement does not create an unbounded queue of obsolete decodes.
- Lazily open the precision worker only after the native result is known to need refinement. Close it after the controller's existing idle/release policy. Do not speculative-prefetch exact frames in this phase.

### 3. Make frame capture timestamp-aware and request-correlated

Introduce an internal result containing the bitmap and the actual decoded presentation timestamp. The GL `FrameReader.queueInputFrame` receives `presentationTimeUs`; propagate that value instead of returning a bitmap alone.

- Every precision request receives a monotonically increasing generation/token and target timestamp.
- Re-arm the custom renderer for each request explicitly. Do not rely on `onPositionReset` because compatible same-GOP seeks may not reset the renderer.
- The GL reader may complete only the currently active request. A frame is accepted only when its decoded PTS is not earlier than the target beyond 1 ms timestamp rounding and is within an accuracy window derived from known frame timing: `max(50 ms, 1.5 × frame duration)`, capped at 250 ms. When frame timing is unknown, use the 250 ms cap; farther frames are not presented as precise.
- Before publishing, verify that the request generation is still current and the source/controller is not disposed. Late callbacks, old seeks, cancelled work and frames outside the acceptance window are discarded.
- Replace the displayed native image only with a timestamp-validated precision result. A precision attempt has a bounded four-second response window; on timeout, unsupported format, decoder error, no frame or cancellation, retain the native fallback. The precision player may stay open under the existing idle-release policy so the next request does not need to reopen the source.

### 4. Restrict precision refinement to colour-safe sources

The existing grabber explicitly converts HDR input to SDR BT.709 for its GL path. That is not a safe replacement for the existing native Dolby Vision-aware thumbnail pipeline.

- Precision refinement is initially limited to verified SDR video.
- Detect HDR and Dolby Vision before publishing a precision bitmap; refuse refinement for HDR/DV and retain the native thumbnail.
- Treat uncertain or missing colour/codec metadata as ineligible rather than guessing. The new precision-only path must fail closed; do not alter the existing fallback mode's current colour behaviour.
- Do not modify the existing native RPU retention, Dolby Vision matrices, HDR handling or colour conversion.
- Do not broaden DRM support. Unsupported or encrypted sources keep their existing fallback behaviour.

### 5. Bound memory, work and lifetime

- Reuse the controller's existing bounded preview cache budgets; cache by actual presentation timestamp within the current source/controller lifetime.
- Permit at most one active precision capture and one latest pending target. New targets supersede older targets.
- Keep the worker off the Compose main thread. GL readback and bitmap conversion remain on the existing rendering path.
- Release the separate player and pending futures on source replacement, controller disposal, idle release and cancellation.
- Do not add network prefetch or additional range readers for every scrub sample.

## Alternatives considered

1. **Implement a full native GOP decoder immediately.** Rejected for the first phase. It needs a new sample-index API, PTS/DTS plumbing, correct FFmpeg send/receive/drain semantics, decoded-frame timestamp propagation, bounded range batching, open-GOP handling and Matroska lacing support. Nuvio's current native decoder is software-based, so its performance and battery cost on long 4K GOPs are unproven. This remains a future optimisation only if device benchmarks show it beats Media3 hardware decoding.
2. **Adopt the new Media3 FrameExtractor module.** Rejected. It is not part of Nuvio's current seven-AAR Media3 family, its default decoder selection is software-preferring, and Media3 issue #3630 documents that 1.11.1 FrameExtractor ignores HLS I-frame trick-play variants. Adding it would expand build and regression risk without solving the current renderer lifecycle issue.
3. **Replace the native feed with the Media3 player.** Rejected. It removes the immediate keyframe fallback, risks colour differences for HDR/Dolby Vision, and creates a blank/loading interval on long GOPs.
4. **Use native keyframes only, as today.** Retained as the fallback, not the final experience. It is fast and colour-safe but cannot provide a frame close to the requested timestamp when the GOP is long.

## Scope boundaries

- Android phones/tablets only for the precision refinement implementation.
- No changes to the main playback player, playback renderer, playback data source, stream selection, DRM, subtitles, audio, download pipeline or iOS actuals.
- No change to native Rust decoding, container parsing, FFmpeg ABI, JNI signatures or native AARs in this phase.
- No Media3 dependency/version changes or new AAR modules.
- Keep HLS fallback behaviour unchanged in the first phase; HLS trick-play/image-track discovery is a separate follow-up.
- PR #375 is open and contains the required long-GOP fallback correction. If it remains unmerged at implementation start, branch from its exact head (`fix/seek-preview-keyframe-fallback-20261218` at `35633f6eedae55daded657c36f5168b6cf8c2c32`) and make the refinement PR target that branch. Retarget/rebase the refinement PR onto `main-build-testing` only after #375 merges. Do not copy or duplicate #375's changes.

## Validation and release gates

### Automated correctness

- Controller tests: native frame remains visible while precision is pending; precision starts only when native distance requires it; the 160 ms debounce coalesces rapid targets; release triggers final refinement; latest generation wins; errors/timeouts retain fallback; disposed controllers ignore callbacks.
- Timestamp tests: GL output PTS is propagated without unit/overflow errors; PTS outside the target accuracy window is rejected; stale same-GOP output is rejected; exact cache keys use actual PTS.
- Android renderer tests: a second request in the same GOP captures a second frame even when `onPositionReset` is not called; rapid forward/backward seeks; cancellation during GL readback; decoder error; end-of-stream; source replacement.
- Colour-routing tests: explicitly signalled SDR can refine; HDR, Dolby Vision and unknown/ambiguous colour signalling cannot replace the native frame.
- Preserve all existing seek-preview, scheduling, cache-budget and playback tests.

### Performance and device validation

Compare against the current branch on the same Android devices and media:
- 1080p and 4K long-GOP SDR H.264 and HEVC; B-frame streams; high-frame-rate and variable-frame-rate samples.
- First native frame latency, precision-refinement latency, actual timestamp error, proportion of requests refined, dropped/stale results, CPU/GPU time, memory, decoder lifetime and battery cost.
- Buffered/local and realistic HTTP sources with headers; include slower network conditions.
- Confirm that continuous scrubbing does not increase work after a newer target supersedes an old one.

No performance improvement is claimed until these measurements are collected. No HDR/DV precision capability is claimed in this phase. A regression in first-image latency, playback, colour handling, resource bounds or cancellation blocks rollout.

## Builder self-review

- No product behaviour is being implemented by this document. The implementation path is intentionally split from PR #375 and is limited to Android preview code.
- The implementation owner must keep the original native frame visible across every pending/error/unsupported path; this is the primary anti-regression invariant.
- The implementation owner must use the existing Media3 1.11.1 custom AARs and preserve their pinned source lineage. Do not add APIs from 1.12.0-rc or FrameExtractor.
- Physical-device performance is not known in advance. It remains a rollout gate, not a reason to block the design proposal or a reason to claim performance.
- If the exact timestamp window rejects common variable-frame-rate content, retain the native frame and report the rejection; do not silently widen the window without tests and measurements.

## Research references

- Android Media3 scrubbing mode: https://developer.android.com/media/media3/exoplayer/scrubbing
- Media3 1.11.1 release notes (including stale-frame fix for flush-skipping scrubbing): https://github.com/androidx/media/blob/1.11.1/RELEASENOTES.md
- Media3 1.11.1 `ScrubbingModeParameters`: https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/ScrubbingModeParameters.java
- Media3 FrameExtractor HLS trick-play issue #3630: https://github.com/androidx/media/issues/3630
- GOP-aware reference implementation (not adopted as a dependency): https://docs.rs/filmcraft-codecs/latest/filmcraft_codecs/gop/index.html
- Nuvio seek preview controller: https://github.com/jeff25steve/NuvioMobile-Enhanced-test/blob/main-build-testing/composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewController.kt
- Nuvio Android frame grabber: https://github.com/jeff25steve/NuvioMobile-Enhanced-test/blob/main-build-testing/composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewFrameSource.android.kt
- Nuvio native thumbnailer: https://github.com/jeff25steve/NuvioMobile-Enhanced-test/blob/main-build-testing/native/thumbs/src/lib.rs
