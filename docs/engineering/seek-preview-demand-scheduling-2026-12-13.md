# Seek-preview demand scheduling improvements

Date: 2026-12-13
Target: `main-build-testing`
Branch: `perf/seek-preview-demand-scheduler-20261213`

## Evidence from the target branch

The existing native feed uses a 320 px frame width, an insertion-ordered cache capped at 100 frames / 24 MiB, and a bounded whole-title prefetch schedule of 48 positions. The fallback preview path already rejects cache entries farther than 2 seconds from the requested bucket.

The previous native prefetch skip predicate used half of the whole-title sampling step (`stepMs / 2`) as a cache hit. For a 2-hour film, the step is approximately 150 seconds, so a thumbnail could suppress work while being tens of seconds away from the requested scrub position. That is inconsistent with the 2-second distance contract used by the fallback path.

The native completion callback reports the timestamp of the decoded keyframe, not the requested timestamp. The Rust API contract is the keyframe at or before the requested position (`native/thumbs/src/lazy.rs` and `native/thumbs/src/session.rs`). Keyframe gaps are source-dependent and can exceed two seconds. Completion must therefore validate the native direction contract (a valid keyframe at or before the target) and reject an older callback when a newer preceding keyframe is already cached, without imposing an arbitrary maximum time distance.

The runtime initially opened/warmed the native seek-preview feed when the duration became available, even while the player snapshot was still loading. The controller paused the later prefetch loop during buffering, but not the initial speculative open. The warm-up also continued after controls were hidden.

## Changes

1. **Precise cache-hit rule.** The 2-second threshold applies only when deciding whether an already cached frame is close enough to skip a refresh. A farther cached frame remains available as a visible fallback, but does not suppress a request for a more relevant frame.
2. **Keyframe-aware completion and publication.** A native frame can acknowledge the pending target when its actual keyframe timestamp is valid and at or before that target, even when the GOP gap exceeds two seconds. Prefetch completion additionally requires that it be the latest cached keyframe at or before the target, so an older delayed callback cannot advance past a newer cached frame. A keyframe after the requested timestamp or a negative timestamp is rejected. Cancelled or timed-out jobs clear their own deferred and target in `finally`, and cancelling speculation cancels the waiter.
3. **Near-playhead-first scheduling.** Preserve the total 48-target budget while sampling ±5, ±10, ±20, ±30 and ±60 seconds around the last scrub position before resuming the existing coarse whole-title coverage. Duplicates and out-of-range positions are excluded.
4. **Playback-safe speculative admission.** Open/warm/prefetch only while controls are visible, the player is not loading/buffering, and the seek-preview feature is eligible. Direct user scrubs still issue requests immediately. Rebuffering or hiding controls cancels only speculative prefetch and retains already decoded cache entries. During an active scrub, the closest available cached thumbnail remains visible while a better target is decoded; the bubble does not revert to its black loading spinner just because the prior frame is more than two seconds away.
5. **Explicit scheduling contracts.** Added host tests for the 2-second cache-hit tolerance, long-GOP previous-keyframe completion/publication, stale prefetch callback rejection, preceding-only fallback selection, local-first ordering, boundary/overflow safety, the 48-target cap, and gating conditions.

## Deliberately unchanged

- Media3 remains pinned to the target branch's existing 1.11.1 custom build.
- The player renderer, `LoadControl`, playback `DataSource`, network cache, headers, cookies, DRM, HLS/DASH, subtitle paths, HDR handling, and decoder selection are untouched.
- Native Rust thumbnail extraction, its 320 px JPEG output, keyframe index, low-priority worker pool, and cache limits are untouched.
- The ExoPlayer fallback frame-grabber and OpenGL readback are untouched.
- The existing ExoPlayer scrubbing mode integration remains unchanged.
- Live TV and torrent/P2P streams remain excluded from seek-preview feed warm-up by the existing eligibility checks.

## Validation

- Added host tests in `SeekPreviewCacheTest` and `SeekPreviewSchedulingTest` for the 2-second cache-hit tolerance, long-GOP previous-keyframe completion/publication, stale prefetch callback rejection, preceding-only fallback selection, local-first ordering, boundary/overflow safety, the 48-target cap, and gating conditions.
- Pure target-order simulation confirmed 48 unique targets for a 2-hour title, correct boundary behavior, and bounded termination at `Long.MAX_VALUE`.
- Branch diff reviewed against the pinned target head.
- Android/Kotlin Gradle tests and device playback benchmarks must be confirmed by CI; no local Gradle run was performed in this connector-only session.

## Research

- Android Developers, Media3 scrubbing mode, updated 2026-12-11: https://developer.android.com/media/media3/exoplayer/scrubbing (Nuvio already has this integration; intentionally not duplicated).
- AndroidX Media3 issue #3630 (filed 2026-12-11), showing 1.11.1 FrameExtractor ignores HLS I-frame trick-play variants: https://github.com/androidx/media/issues/3630. This rules out blindly replacing the existing multi-format pipeline with FrameExtractor.
- NextPlayer merged thumbnail improvement PR #1474 (2026-01-04): https://github.com/anilbeesetti/nextplayer/pull/1474
- NextPlayer thumbnail OOM fix (2026-03-30): https://github.com/anilbeesetti/nextplayer/commit/f67b637f0c38aaf024f910377f93a2651c73ab95. Its image-size guidance is not directly applicable to Nuvio's already 320 px native seek-preview JPEGs.
- NuvioTV seek-preview FrameScout PR #1482 (opened 2026-04-21, updated 2026-12-09): https://github.com/NuvioMedia/NuvioTV/pull/1482. Its source restrictions and community-reported failures mean it is not adopted as a replacement.

No social/community performance measurements were used as proof. Community posts are treated as caveats and implementation leads only; the fixes above derive from executable target-branch code and explicit cache/preview contracts.
