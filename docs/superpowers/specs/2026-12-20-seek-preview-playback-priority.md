# Seek Preview Playback-Priority Gate

## Problem

The Android seek-preview controller correctly stops whole-feed speculative prefetch when the primary player reports loading. However, the precision-frame path is a separate Media3 ExoPlayer instance and is not gated by that same loading state. SeekPreviewController.playbackBuffering currently cancels only prefetch, while schedulePrecisionRefinement checks visibility, feed availability and disposal but not primary playback loading.

The precision player can therefore continue preparing/seeking/decoding a second copy of the active stream while the main player is trying to recover from buffering. This is optional UI work competing with the user's primary playback.

## Repository evidence

- SeekPreviewController.playbackBuffering cancels speculative prefetch but does not cancel precision extraction.
- schedulePrecisionRefinement can start during loading because its admission check omits playbackBuffering.
- SeekPreviewPrecisionSource.android.kt owns a dedicated ExoPlayer; cancel() cancels the current capture future, while close() releases the dedicated player.
- The runtime propagates playbackSnapshot.isLoading into seekPreview.playbackBuffering.
- The existing preview feed remains the cheap fallback and does not need to be removed or changed.

## Hypothesis

Treat precision extraction as lower priority than the actual video stream. On a primary-player loading transition, cancel any active precision request and release its dedicated player. Retain the latest still-relevant requested target, and only resume it after loading ends and a short settling delay. Continue to let native thumbnail previews operate as the immediate fallback.

This should reduce unnecessary parallel stream reads/decoder use during rebuffering and after a seek. It does not make the provider or main player's network faster; user-visible benefit must be confirmed by device profiling.

## Design

1. Add a small identity-safe pending-target holder. A newer seek replaces the old pending target, and an older completion cannot clear a newer request for the same timestamp.
2. Centralize precision admission: preview must remain enabled, the controller must be alive, a native feed must exist, and the primary player must not be loading.
3. When loading starts:
   - stop thumbnail prefetch (existing behavior);
   - cancel/invalidate precision extraction;
   - release the precision player to stop optional work and return decoder resources;
   - retain the latest precision target for recovery.
4. When loading ends, restart precision only for the current pending target after a 750 ms settling delay, and only if the preview remains enabled, undisposed and backed by the native feed.
5. Clear the pending target and pending resume job when preview speculation is disabled, a sufficiently close native frame makes refinement unnecessary, a precision attempt succeeds/fails permanently, or the controller is disposed.
6. Do not change main-player state, stream requests, Media3 version, renderer selection, preview dimensions, UI, or public APIs.

## Safety and compatibility

- No new dependencies or permissions.
- No changes to the main ExoPlayer/libmpv pipeline.
- The native thumbnail remains visible while precision work is suspended.
- Only the most recent seek target may resume.
- A buffering transition cancels the precision future before releasing the precision player.
- A stale completion must never clear or publish over a newer target.
- No iOS, Android TV, or TV-specific changes.

## Tests

- Precision admission is denied while primary playback is buffering, even when the feed and preview are enabled.
- Admission is restored only when playback is no longer loading and the controller remains eligible.
- Only the newest deferred target is retained.
- A stale completion cannot clear a newer target, including an identical timestamp.
- Hiding/disabling or disposing clears the deferred target so it cannot resume.
- Existing precision-policy, seek-preview lifecycle and scheduling tests remain green.

## Validation limits

No local repository checkout or device benchmark is available in this session. Use the repository's exact-head Android host regression and Android build workflows. Do not claim a measured reduction in rebuffering or startup time without representative Android device traces.
