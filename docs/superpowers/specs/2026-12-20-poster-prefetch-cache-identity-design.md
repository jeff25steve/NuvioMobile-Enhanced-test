# Poster prefetch cache identity and fallback parity

**Date:** 20 December 2026  
**Status:** Design approved under the user's standing request to continue theory and implementation  
**Target:** `main-build-testing`  
**Scope:** Home shelf poster prefetch and the platform image-request policy it shares with displayed poster cards

## Intent

Make a poster prefetched just ahead of the visible window populate the same Coil memory/disk cache identity that the visible card will request. Preserve the existing shelf prefetch window, image sizing, scaling, image presentation and request cancellation behavior.

## Evidence and current behavior

- Coil is pinned to **3.6.3** in `gradle/libs.versions.toml`.
- Home shelves call `PosterRowImagePrefetchEffect` from `HomeCatalogSection.kt`. The current policy skips two LazyRow cache neighbours and enqueues up to six further items. Its request is disposed when the item leaves that window.
- `NuvioPosterCard` renders its artwork with `NuvioAsyncImage(..., animateIfPossible = false)`.
- On Android, `NuvioAsyncImage.android.kt` explicitly sets `memoryCacheKey("home-collection:$url:$decoderMode")`, `diskCacheKey(url)`, and uses `BitmapFactoryDecoder` for static GIF/WebP artwork.
- The common shelf prefetch currently builds a separate request. It leaves the memory and disk keys to Coil's default keyer, and adds a fallback URL as a memory-cache-key extra for the interceptor. This means the prefetched primary/fallback entries are not guaranteed to match the explicit keys requested by the displayed Android card.
- The actual displayed card handles fallback by switching to a separate image request for the fallback URL. The prefetch currently relies on the custom interceptor instead; on platforms without that interceptor it does not follow the same fallback path.
- Coil 3.6.3 documents that an enqueued request without a target preloads into disk and memory caches. Its `ImageRequest.Builder.memoryCacheKey` API explicitly overrides the generated key when set, and `memoryCacheKeyExtras` are part of the key identity.

The defect is a mismatch between the identity/policy of the request that is prefetched and the one later displayed. It is not evidence that the six-item window itself is too small, and no claim is made about a measured frame-time improvement until a device benchmark is run.

## Goals

1. Build Android visible and prefetch poster requests through one platform-specific request-policy function, so the primary URL, explicit memory key, disk key and static/animated decoder policy cannot drift.
2. Keep iOS requests on Coil's existing automatically generated key policy, matching the current iOS visible-image path.
3. Prefetch fallback artwork as its own request only after the primary prefetch fails. Give it the same key/decoder policy as the visible fallback request.
4. Dispose both primary and fallback requests when an item leaves the prefetch window or the composable effect is cancelled.
5. Make the cancellation group safe if a fallback callback races with window disposal: adding a request after disposal must dispose it immediately.
6. Retain the current six-item ahead bound, two-item skip, LazyRow cache window, image dimensions, scale, and poster UI behavior.

## Non-goals and anti-goals

- Do not increase the number of prefetched posters or change their scheduling priority.
- Do not change image URLs, fallback selection, image sizing, poster shape, scale, animation opt-in, or card appearance.
- Do not change global Coil memory/disk cache sizes, image-loader concurrency, network policy, retries, or decoder registration.
- Do not add a dependency, persisted setting, schema change, or new UI.
- Do not touch `HomeCatalogSection.kt` or catalogue detail metadata prefetch in this change; PR #394 currently owns that file.
- Do not share a static decoded frame with an explicitly animated image request. The decoder mode remains part of Android's memory key.

## Approaches considered

### A. Change only the prefetch key

This is smaller, but the current fallback extra still makes keys differ from the displayed fallback request, and the static GIF/WebP decoder policy can remain inconsistent. Rejected as incomplete.

### B. Share a platform-aware poster request policy (selected)

Add a common expect/actual request-builder function. Android sets the exact memory key, disk key and static GIF/WebP decoder used by the visible poster. The Android visible request and common prefetch both call it. iOS supplies a no-op actual because both its visible string-model requests and prefetch requests use Coil's generated keys. Primary prefetch failure starts one separate fallback request using the same builder; a composite disposable owns both requests. This directly fixes identity and fallback parity without changing prefetch breadth or UI behavior.

### C. Disable decoded-memory prefetch

A disk-only request could avoid decoding work, but it discards the in-memory warm-up that Coil's current enqueue path is intended to provide. It is less likely to make a poster visible immediately and does not address the key mismatch. Rejected.

## Design decisions

- Add `configurePlatformPosterImageRequest(imageUrl, animateIfPossible)` as an expect extension on `ImageRequest.Builder` in common UI infrastructure.
- Android actual: set `memoryCacheKey(imageMemoryCacheKey(imageUrl, animateIfPossible))`, `diskCacheKey(imageUrl)`, and the same `BitmapFactoryDecoder.Factory` rule used by Android display.
- iOS actual: return the builder unchanged; both displayed static images and prefetch retain Coil's generated memory/disk keys.
- Prefetch primary and fallback requests use the same explicit size and scale as today. For home shelf posters, animation remains disabled, matching `NuvioPosterCard`.
- Primary failure can enqueue at most one fallback request. The fallback uses its own URL as its cache identity and does not inherit the primary URL's key extras.
- A request group owns all `Disposable` children for one item. Disposal is idempotent and race-safe; it detaches children under its lock and calls each `dispose()` outside the lock. A child added after the group is disposed is disposed immediately.
- No changes are made to other image request types such as logos, avatars, detail backdrops or animated playback.

## Acceptance criteria

- For Android static poster URLs, the prefetch builder and visible poster builder yield identical memory and disk keys.
- Static GIF/WebP prefetch uses the first-frame decoder and the same static memory key as the visible card.
- An animated-policy request, if explicitly constructed, has a distinct memory key and does not receive the static decoder.
- iOS static display and prefetch continue using Coil's default keying; no explicit Android key is introduced there.
- A primary error can queue one fallback request whose key is the fallback URL's visible-image key.
- Leaving the prefetch range disposes both primary and fallback requests.
- Fallback arriving after disposal is immediately disposed and cannot leak a new request.
- Existing prefetch window, overflow handling, sizing, scale, custom artwork choice, UI and animation presentation remain unchanged.
- No new dependencies, global cache changes, common product behavior changes, detail-prefetch edits, or iOS UI changes.

## Validation

- Common tests cover request-group disposal, add-after-dispose, idempotence, and existing range/fallback selection behavior.
- Android host tests exercise the real platform request builder for explicit memory key, disk key and static GIF/WebP decoder parity.
- Run the repository's normal PR Android host regression and Full Debug validation on the exact head. This environment has no local repository checkout or Gradle wrapper, so no local Gradle result may be claimed.
- Review the full changed-file set and verify no overlap with PR #394's `HomeCatalogSection.kt` changes before opening the PR.
