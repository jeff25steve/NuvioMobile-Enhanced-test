# Metadata Source-Aware Cache Implementation Plan

> **For agentic workers:** Follow the approved metadata source-aware cache design in `docs/superpowers/specs/2026-12-06-metadata-source-aware-cache-design.md`.

**Goal:** Prevent a cached fallback metadata result from silently suppressing a later retry of an installed preferred provider.

**Architecture:** Add typed source provenance and a pure revalidation policy. Integrate the policy into the detail repository so cached content remains available while only the preferred provider is retried under a bounded backoff.

**Tech Stack:** Kotlin Multiplatform, kotlinx.coroutines 1.10.2, existing repository cache and provider APIs.

**Spec:** `docs/superpowers/specs/2026-12-06-metadata-source-aware-cache-design.md`

## Global Constraints
- Keep the change limited to metadata cache provenance and preferred-provider refresh behavior.
- Do not change preferred-provider ordering or remove compatible fallbacks.
- Do not add dependencies or start local builds.
- Never discard last known-good metadata after a failed refresh.

## Review Focus
- A preferred provider that is not installed must not cause repeated network work.
- A cached result from the preferred provider must remain a direct cache hit.
- A failed preferred-provider retry must retain the cached fallback.
- A changed preferred provider must not inherit another provider's cooldown.
- A backwards-moving clock must not cause retry loops.
- Offline visits must not consume the preferred-provider retry window.
- A stale detail-screen enrichment fingerprint must be rebuilt before provider revalidation.
- Unpinned, server, TMDB and offline metadata paths must retain correct source identity.

## Files
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsCachePolicy.kt`
- Create: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/details/MetaDetailsCachePolicyTest.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsRepository.kt`

## Tasks
1. Add failing policy tests for source-aware preferred-provider refresh eligibility, offline suppression, and enrichment-ordering suppression.
2. Implement typed metadata sources and the pure backoff/availability policy.
3. Store actual source provenance on every metadata cache write path, including add-on, TMDB, server and offline metadata.
4. Revalidate only the preferred compatible manifest when a cached result came from another source; preserve cache data if retry fails.
5. Verify the Android host regression suite and inspect the complete PR diff for unrelated changes.
