# TMDB Detail Enrichment Parity Implementation Plan

> **For agentic workers:** Native implementation in the current session, then independent whole-branch review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Populate the existing detail-page cast, production, collection and related-title sections reliably through TMDB enrichment while preserving explicit opt-out.

**Architecture:** Keep the existing UI and enrichment service. Resolve an absent enabled preference to true, preserve stored false, invalidate both metadata and enrichment caches when settings change, and partition the enrichment cache by the flags that determine fetched subresources.

**Tech Stack:** Kotlin 2.5.0, kotlinx.coroutines 1.11.0, Kotlin Multiplatform commonMain/commonTest, existing TMDB service and repositories.

**Spec:** `docs/superpowers/specs/2026-12-10-tmdb-detail-enrichment-design.md`

## Global Constraints

- No new dependencies or APIs.
- Preserve explicitly saved TMDB disabled state.
- Keep all work in the existing shared metadata pipeline.
- Do not alter detail UI components or fabricate metadata.
- Do not run Gradle builds or CI without user authorization.

## Review Focus

- Unset profile preference enables TMDB, but explicit false remains false.
- Setting changes invalidate metadata on both Android and iOS via common code.
- Turning optional collections/recommendations/trailers on cannot reuse a cache entry created with those requests off.
- Turning features off still suppresses their rendering and does not change unrelated metadata.
- Missing/invalid TMDB IDs continue to retain add-on metadata without crashing.

---

### Task 1: Lock default-on migration and cache identity with common tests

**Files:**
- Create: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/tmdb/TmdbDetailEnrichmentSettingsTest.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbSettingsRepository.kt` (add pure preference resolver)
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbMetadataService.kt` (add pure cache-key builder)

**Interfaces:**
- `resolveTmdbEnabledPreference(stored: Boolean?): Boolean`
- `tmdbEnrichmentCacheKey(tmdbId, mediaType, normalizedLanguage, titleLanguage, useTrailers, useMoreLikeThis, useCollections): String`

- [ ] Write tests for null => true and preservation of explicit true/false.
- [ ] Write tests proving identical fetch flags reuse a key and toggling each of the three fetch-affecting flags changes it.
- [ ] Run the common test source through the narrow Kotlin harness or project test target to observe the expected failures before production changes.

### Task 2: Implement preference migration and settings invalidation

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbSettings.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbSettingsRepository.kt`

- [ ] Use the pure preference resolver for the absent stored value; set initial repository/model default consistently.
- [ ] Route enabled, language, and generic option changes through the existing metadata invalidation path.
- [ ] Clear TMDB enrichment caches inside metadata invalidation so toggling subresource options cannot retain partial payloads.
- [ ] Consolidate profile reload invalidation so changed persisted settings invalidate once, while first load does not wipe state.

### Task 3: Partition and clear TMDB enrichment caches correctly

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbMetadataService.kt`

- [ ] Build the enrichment cache key from media identity, language, title language and the three fetch-affecting flags.
- [ ] Clear both the primary enrichment and episode-enrichment caches through the existing clear operation.
- [ ] Keep all existing settings gates in `applyEnrichment` and preserve null/malformed metadata fallbacks.

### Task 4: Verify and package the change

**Files:**
- Review: Task 1–3 files and their diffs.

- [ ] Run the new common tests in the narrow harness and confirm they pass.
- [ ] Run source-level verification for all changed files and inspect the complete PR diff.
- [ ] Do not start the full Gradle build or CI; report that validation boundary in the PR.
- [ ] Create one substantive PR against `main-build-testing` with root cause, migration semantics, cache correctness and test evidence.
