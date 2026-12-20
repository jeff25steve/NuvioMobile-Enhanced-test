# Event-driven pressure-aware native playback read-ahead

**Date:** 20 December 2026  
**Status:** Implemented; exact-head CI validation pending  
**Target:** `main-build-testing`  
**Scope:** Android phone/tablet ExoPlayer native read-ahead memory only

## Problem and evidence

`PlaybackBuffering.android.kt` optionally wraps selected progressive VOD sources in `NativeReadAheadDataSource`. The producer reads ahead into `SharedMemory` blocks on Android 8.1+ (or mapped temporary files on older supported versions), with each block capped at 16 MiB. The consumer drains the queue in byte order; consumed blocks are normally recycled while the producer remains active.

The current read-ahead ceiling is fixed from total physical RAM (`/proc/meminfo`), clamped to 256–2000 MiB. Native read-ahead can therefore use a large configured budget without adapting when Android tells an app to release resources.

Android's current guidance is important here: `ActivityManager.getMemoryInfo()` is documented as not recommended for polling; `ComponentCallbacks2.onTrimMemory()` is preferred. Android 14 also stopped delivering the legacy `TRIM_MEMORY_RUNNING_MODERATE`, `RUNNING_LOW`, and `RUNNING_CRITICAL` levels, while continuing to expose UI-hidden/background trim events. Android 14 no longer calls `ComponentCallbacks.onLowMemory()`.

Therefore, this implementation is event-driven. It adds no periodic ActivityManager Binder query to the player loading or rendering path, and does not claim that current Android versions provide a foreground running-low callback that they no longer send.

## Intended result

Keep the existing configured/physical-RAM budget exactly as it is when no OS trim event is active. Do not change the default setting, user setting, ExoPlayer `LoadControl`, disk cache, playback start threshold, or normal healthy foreground buffering.

Use one process-wide Android memory-pressure state, driven by platform lifecycle callbacks:

1. `NuvioApplication.onTrimMemory(level)` sets pressure when Android sends a trim level at or above `TRIM_MEMORY_RUNNING_MODERATE`. Legacy running-low levels are treated as a 30-second cooldown because Android does not send a matching recovery callback; UI-hidden/background levels remain active until foreground recovery.
2. `NuvioApplication.onLowMemory()` applies the same bounded 30-second cooldown for older OS versions where that callback is still delivered.
3. `MainActivity.onStart()` clears the background and temporary pressure state as the app returns to the foreground. The timer also expires automatically if no foreground transition occurs.
4. While pressure is active, cap new native read-ahead capacity to `min(configuredCapacity, 128 MiB)`. The ceiling matches the existing low-end default policy: the current minimum safe buffer limit is 256 MiB and the default native read-ahead budget is half of that.
5. Never discard queued chunks. They remain valid media bytes and are consumed in order.
6. Free any idle recycled blocks when the producer or consumer observes a pressure state, and stop recycling newly consumed blocks while pressure remains active.
7. When the main app Activity returns to foreground, restore the original configured capacity and normal block recycling automatically; no player recreation or setting change is required.

The 128 MiB ceiling only affects the opt-in native read-ahead path. It does not change standard ExoPlayer buffering or the healthy foreground fast path.

## Platform limitation

On Android 14 and later, applications are not notified of the old running-low trim levels while they remain visible; `onTrimMemory` still provides UI-hidden/background signals. This design deliberately honors those documented signals rather than repeatedly polling a service against Android's guidance. It can therefore reduce native read-ahead for background playback on modern Android and for running-low events on older Android, but it does not claim to detect every foreground system-wide pressure event on Android 14+.

## Alternatives considered

- **Poll `ActivityManager.MemoryInfo.lowMemory` every second:** rejected. `ActivityManager.getMemoryInfo()` explicitly says polling is not recommended and recommends trim callbacks instead; it would also add periodic Binder work to playback loading.
- **Use `availMem`/`threshold` to invent a proportional budget:** rejected. Android documents available memory as non-absolute, and per-device kernel behavior varies.
- **Permanently reduce every device to 128 MiB:** rejected because it reduces the existing high-capacity fast path for healthy devices.
- **Rely on legacy running trim levels on every OS:** rejected because Android 14 stopped sending those events to apps.
- **Drop queued chunks when pressure appears:** rejected because it would skip media bytes or require a more invasive source restart.
- **Disable read-ahead completely during pressure:** rejected because it requires a risky handover from the queued producer to the upstream data source.

## Safety and compatibility boundaries

- Android-only: no common, iOS, desktop, player UI, settings UI, persisted schema, or dependency changes.
- No periodic polling or Binder calls from `DataSource.read()` or the read-ahead producer.
- No behavior change on the healthy foreground path; the configured budget is still used exactly.
- Pressure is a process-wide volatile flag set by Android callbacks, so the producer and consumer can see it without blocking on system services.
- Free recycled blocks outside the queue lock. SharedMemory unmap/close must never extend the critical section.
- A pressure transition while upstream `read()` is already blocked may allow only the already-read 32 KiB scratch chunk to be queued beyond the new ceiling; pressure-mode native block allocation is sized to those bytes, not a full additional 16 MiB block.
- Existing queued data remains intact and is drained in order.
- Legacy running-level trim and `onLowMemory` events have a 30-second cooldown so a missing recovery callback cannot leave the cap active indefinitely.
- `onStart()` recovery clears background and temporary pressure when the main app Activity returns to foreground. Android callbacks after that point can reapply pressure.

## Acceptance criteria

- Healthy foreground snapshots preserve the existing configured capacity exactly.
- An OS trim event at or above `TRIM_MEMORY_RUNNING_MODERATE` caps native read-ahead to 128 MiB or lower if the configured budget is smaller.
- An older-platform `onLowMemory()` event applies the same cap.
- Legacy running-low and `onLowMemory` pressure expires after 30 seconds; returning the main Activity to foreground clears all pressure immediately.
- Pressure prevents block recycling and frees the idle recycled pool without touching queued media bytes.
- Pressure changes are visible to the consumer even if the producer is stalled waiting for upstream network data.
- While pressure is active, each newly allocated native block is no larger than the bytes already fetched into the scratch buffer.
- Shared-memory freeing remains outside the queue lock.
- No ActivityManager memory polling or one-second Binder calls are introduced.
- Existing block sizing, queue ordering, cancellation, close, mapped-memory cleanup, and playback buffering tests remain valid.
- No dependency, storage, settings, default, playback-quality, or UI behavior changes on healthy devices.

## Validation

Added deterministic Android host tests for trim-level mapping, low-memory callback state, foreground recovery, unchanged healthy capacity, pressure capacity, and block recycle policy. Confirmed by source review that the consumer's pressure check is a volatile process-state read, not a system-service poll. The normal PR-required Android host and full Debug checks on the exact PR head remain required; no manual workflow dispatch.
