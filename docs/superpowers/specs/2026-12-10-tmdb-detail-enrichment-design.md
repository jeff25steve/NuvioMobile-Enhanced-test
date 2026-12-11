# Rich detail metadata parity design

## Intent

Restore the enriched detail-page data visible in the Enhanced reference: cast portraits and character credits, production-company/network entries, collection posters, and More Like This recommendations. The existing target-branch UI already contains these renderers; the failure is in whether TMDB enrichment runs and whether cached results are refreshed when its settings change.

## Root cause established from source

- `TmdbSettingsRepository` defaults `enabled` to false and loads an absent persisted preference as false.
- `TmdbMetadataService.enrichMeta` returns the original add-on metadata immediately when TMDB is disabled. The original metadata may contain names, but commonly lacks TMDB person photos/IDs, production logos/IDs, collection membership and recommendations.
- `DetailCastSection` only renders photos and enables person navigation when person photo/ID data is present. `DetailProductionSection` only renders when production/network data exists. The collection and related-title rails require their respective populated fields.
- TMDB setting changes do not consistently invalidate metadata/enrichment caches. The main enrichment cache key omits fetch-affecting flags for trailers, recommendations and collection items.

## Goals

- Enable TMDB enrichment by default only when a profile has no saved TMDB enabled preference.
- Preserve an explicit saved `false`; users who deliberately disabled TMDB remain opted out.
- Invalidate detail and TMDB enrichment caches when relevant settings change so the open or next detail route is rebuilt from current settings.
- Include all fetch-affecting settings in the TMDB enrichment cache key.
- Add common tests for unset/default preference resolution and enrichment cache-key invalidation.

## Non-goals

- Do not replace or redesign detail-screen UI components.
- Do not invent cast photos, production entries, collections or recommendations when source data is unavailable.
- Do not add a dependency or change TMDB endpoints in this change.
- Do not change the user's explicit TMDB-off preference.

## Approaches

1. **Rely on manual enablement:** lowest code impact, but does not restore parity for profiles with no saved preference and leaves cache invalidation defects in place.
2. **Enable on unset, preserve explicit opt-out, and repair invalidation/cache identity:** selected. It uses the existing built-in TMDB key path and existing enrichment/rendering pipeline; no duplicate UI or new service is required.
3. **Always call TMDB regardless of the setting:** rejected because it makes the existing opt-out ineffective.

## Constraints and implementation calls

- Shared Kotlin Multiplatform source remains the source of truth for the metadata pipeline.
- The missing preference is treated as the new default-on state; a stored `false` remains false.
- Every actual TMDB setting change clears the TMDB enrichment cache and detail metadata cache, using existing repository invalidation APIs.
- The TMDB enrichment cache identity includes the switches that change which network subresources are fetched: `useTrailers`, `useMoreLikeThis`, and `useCollections`.
- Tests stay in `commonTest`; no full build or CI is started without authorization.

## Acceptance

- An unset stored enabled preference resolves to enabled.
- Explicit true and false preferences are preserved.
- Different fetch-affecting option combinations cannot reuse an incomplete enrichment cache entry.
- Existing UI sections continue to render only when real metadata is available.
- Existing explicit opt-out and all existing metadata fallbacks remain intact.
