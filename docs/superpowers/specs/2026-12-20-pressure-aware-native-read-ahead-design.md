# Pressure-aware native playback read-ahead

**Date:** 20 December 2026  
**Status:** Approved design; implementation not yet applied  
**Target:** `main-build-testing`  
**Scope:** Android phone/tablet ExoPlayer native read-ahead memory only

## Problem and evidence

`PlaybackBuffering.android.kt` optionally wraps selected progressive VOD sources in `NativeReadAheadDataSource`. The producer reads ahead into `SharedMemory` blocks on Android 8.1+ (or mapped temporary files on older supported versions), with each block capped at 16 MiB. The consumer drains the queue in byte order; consumed blocks are normally recycled while the producer remains active.

The current read-ahead ceiling is fixed when the data-source factory is assembled. `PlaybackMemoryInfo.safeBufferLimitMb()` uses total physical RAM (`/proc/meminfo`), clamps that to 256–2000 MiB, and `nativeReadAheadBytes()` allows up to half of it by default or the configured target in custom mode. On a high-memory phone this can authorize a very large native prefetch budget even when Android is currently under system-wide memory pressure.

Android provides `ActivityManager.getMemoryInfo(MemoryInfo)` and a `MemoryInfo.lowMemory` signal specifically indicating that the system currently considers itself low on memory. `availMem` is an estimate and should not be treated as an absolute free-RAM count; this design therefore uses Android's own boolean signal rather than introducing a guessed threshold from `availMem`.

Recent Android versions also no longer deliver several legacy `ComponentCallbacks2` low/critical trim levels to apps (the callback is principally useful for background/UI-hidden trimming). Polling the live `ActivityManager.MemoryInfo` from the existing background read-ahead producer is therefore a better fit for active foreground playback than depending on those callbacks.

## Intended result

Keep the existing configured/physical-RAM budget exactly as it is whenever Android does not report low memory. Do not change the default setting, user setting, ExoPlayer `LoadControl`, disk cache, playback start threshold, or normal healthy-device buffering.

While `MemoryInfo.lowMemory` is true:

1. Temporarily cap native read-ahead to `min(configuredCapacity, 128 MiB)`. The 128 MiB ceiling is grounded in the existing policy: the current minimum `safeBufferLimitMb()` is 256 MiB and the default native read-ahead budget is half of that. This is a conservative fallback already represented by current product behavior, not a new low-memory-only buffer expansion.
2. Recheck the OS signal no more often than once per second, but do so during an active read-ahead session. A one-time snapshot at playback creation is insufficient because system memory pressure can change while a long video is playing.
3. Do not allocate a new block while queued bytes are at or above the current effective ceiling. Re-evaluate the ceiling after a consumer read wakes the producer, and at least once per second while it is blocked.
4. Stop retaining consumed native blocks in the reusable free-block pool while pressure is active. Release idle recyclable blocks already in that pool after observing pressure. Existing queued chunks must remain intact and be consumed in order; never drop, skip, truncate, or seek playback data.
5. When Android clears `lowMemory`, restore the original configured capacity and normal block recycling automatically, without recreating the player or changing a user setting.

If the system query fails, retain the last successfully observed pressure state. If no valid pressure state has been observed yet, preserve the current configured capacity; do not make healthy devices more conservative because a platform query failed.

## Alternatives considered

- **Keep the current physical-RAM-derived ceiling:** preserves performance but does not react when other apps or system services consume memory after Nuvio starts playback.
- **Permanently reduce every device to 128 MiB:** simple, but reduces the existing high-capacity fast path on healthy devices; rejected.
- **Use `availMem`/`threshold` to invent a proportional budget:** Android explicitly says available memory is not an absolute value. A locally guessed ratio may behave differently across kernel/device vendors; rejected in favor of `lowMemory`.
- **Rely on `onTrimMemory`/`onLowMemory` callbacks:** callback delivery has changed on newer Android versions, and a background/UI callback does not reliably express active foreground playback pressure; rejected as the primary signal.
- **Drop queued chunks when pressure appears:** would skip already-read media bytes or require a more invasive source restart; rejected. The consumer must drain valid queued bytes in order.
- **Disable read-ahead completely during low memory:** would require a safe handover from the queued producer to the upstream data source and can deadlock or change playback scheduling; rejected.

## Safety and compatibility boundaries

- Android-only: no common, iOS, desktop, player UI, settings UI, or persisted schema changes.
- No new dependencies.
- No changes when the OS reports healthy memory. The old capacity calculation and user configuration remain the baseline.
- Low-memory behavior is temporary and bounded; the configured budget is not overwritten or persisted.
- The existing producer/consumer ordering, cancellation, close semantics, shared-memory cleanup, and disk-cache selection must remain unchanged.
- Memory-pressure sampling must run off the UI/playback consumer path and be rate-limited to at most one system query per second per budget instance.
- Release of recycled blocks must happen outside the session lock; SharedMemory unmap/close can perform cleanup and must not extend lock hold time.
- The session must never exceed the current effective queued-byte ceiling except for at most one already-read 32 KiB upstream chunk at a policy transition; if possible preserve the exact cap with the existing read-limit calculation.
- A pressure transition may temporarily leave more than 128 MiB already-queued bytes resident; those bytes are valid media and are released naturally as playback consumes them. No correctness trade-off is allowed for immediate memory reclamation.

## Acceptance criteria

- Healthy-memory snapshots return exactly the same effective capacity as the current implementation.
- Low-memory snapshots cap the effective queued-byte budget at 128 MiB or lower if the user's configured budget is smaller.
- A pressure transition during playback prevents new queued allocations above the new budget as the consumer drains the existing queue.
- Idle recycled blocks are freed after pressure is observed; subsequent consumed blocks are freed rather than retained for reuse.
- When pressure clears, the original configured budget and reuse behavior resume automatically.
- Query failures preserve the last valid state and never throw into playback.
- Memory polling is throttled and does not run on the playback consumer thread.
- Existing block sizing, queue ordering, cancellation, close, mapped-memory cleanup, and playback buffering tests remain valid.
- No dependency, storage, settings, default, playback-quality, or UI behavior changes on healthy devices.

## Validation

Add deterministic Android host tests with injected low-memory and clock providers. Cover healthy budget preservation, low-memory cap, respecting a lower user budget, one-second sampling throttle, recovery, failed-sample behavior, and no block recycling under pressure. Extend existing `NativeReadAheadSizingTest` coverage for pressure-aware recycling. Run the normal PR-required Android host and full Debug checks on the exact PR head; no manual workflow dispatch.