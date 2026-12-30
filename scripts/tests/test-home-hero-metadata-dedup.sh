#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
META_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeHeroMetaRepository.kt"
DETAILS_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsRepository.kt"
OWNER_TEST_SOURCE="$ROOT_DIR/composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/details/MetaDetailsPosterNavigationTest.kt"
RELEASE_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeHeroReleaseInfo.kt"
HERO_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroSection.kt"
HOME_SCREEN_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeScreen.kt"
HERO_COMPONENT_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroSection.kt"
UNIT_TEST_SOURCE="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeHeroMetaRepositoryTest.kt"
RELEASE_TEST_SOURCE="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeHeroReleaseInfoTest.kt"
PERFORMANCE_REVIEW="$ROOT_DIR/docs/engineering/android-startup-critical-path-review.md"

for source in "$META_SOURCE" "$DETAILS_SOURCE" "$OWNER_TEST_SOURCE" "$RELEASE_SOURCE" "$HERO_SOURCE" "$HOME_SCREEN_SOURCE" "$HERO_COMPONENT_SOURCE" "$UNIT_TEST_SOURCE" "$RELEASE_TEST_SOURCE" "$PERFORMANCE_REVIEW"; do
  [ -s "$source" ] || {
    echo "FAIL: Home hero metadata source is missing or empty: $source" >&2
    exit 1
  }
done

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

count_fixed() {
  grep -F -c "$1" "$2" || true
}

# HomeHeroMetaRepository is the one owner of Home carousel detail loading.
[ "$(count_fixed 'MetaDetailsRepository.fetchForHomeHero(' "$META_SOURCE")" -eq 1 ] ||
  fail "Home hero metadata must have exactly one centralized MetaDetailsRepository fetch path."
grep -Fq 'if (MetaDetailsRepository.isCurrentMetadataOwner(metadataRevision)) fetchDetails(item, metadataRevision)' "$META_SOURCE" ||
  fail "Home hydration must carry its planned revision through the owner-checked provider admission."
grep -Fq 'MetaDetailsRepository.fetchForHomeHero(type = item.type, id = item.id, expectedRevision = metadataRevision)' "$META_SOURCE" ||
  fail "Home hydration must pass the same metadata revision to its centralized fetch."
hero_repository_fetch="$(awk '
  /^    internal suspend fun fetchForHomeHero\(/ { capturing = 1 }
  capturing && /^    }/ { print; exit }
  capturing { print }
' "$DETAILS_SOURCE")"
[ -n "$hero_repository_fetch" ] || fail "Could not extract the central Home hydration boundary."
printf '%s\n' "$hero_repository_fetch" | awk '
  index($0, "val captured = ownerSlot.currentIfValidWhen { metadataRevision.value == expectedRevision } ?: return null") { capture = NR; captures++ }
  index($0, "fetchMetadata(") { fetch_calls++ }
  index($0, "currentOwner(") || index($0, "ownerSlot.currentIfValid()") { recaptures++ }
  index($0, "return fetchMetadata(type, id, cacheResult = true, useCache = true,") { fetch = NR; fetches++ }
  index($0, "purpose = AddonMetaPurpose.Display, allowOfflineCached = false, requiredOwner = captured)") { owner = NR; owners++ }
  END { exit !(captures == 1 && fetch_calls == 1 && recaptures == 0 && fetches == 1 && owners == 1 && fetch > capture && owner == fetch + 1) }
' || fail "Home hydration must capture its admitted revision before fetching, reuse online details, and never recapture a replacement owner."
grep -Fq 'queuedHeroHydrationCannotReadReplacementOwnersCache()' "$OWNER_TEST_SOURCE" ||
  fail "The actual repository must retain the delayed Home hydration owner-replacement regression."
grep -Fq 'needsHomeHeroDetailsFetch(cachedMeta, repositoryCachedDetails)' "$META_SOURCE" ||
  fail "The hero repository must reuse details already loaded into its own state."
grep -Fq 'MetaDetailsRepository.peekForHomeHero(item.type, item.id, metadataRevision)' "$META_SOURCE" ||
  fail "The shared hero loader must reuse details from the current shared metadata cache lifetime."
if grep -Fq 'MetaDetailsRepository.peek(item.type, item.id)' "$META_SOURCE"; then
  fail "The hero loader must not repopulate its cache from still-visible, invalidated detail UI."
fi
grep -Fq 'cachedMeta?.details' "$META_SOURCE" ||
  fail "Existing hero detail payloads must be reused instead of fetched again."
grep -Fq 'description = description?.takeIf { it.isNotBlank() }' "$META_SOURCE" ||
  fail "The shared hero mapper must preserve a non-empty catalogue synopsis."
grep -Fq 'details?.description?.takeIf { it.isNotBlank() }' "$META_SOURCE" ||
  fail "The shared hero mapper must fill a missing synopsis from metadata."
# The mapper delegates release presentation to the single exact resolver.
# Retain the former catalogue-first/details-fallback contract inside that
# resolver; its new terminal-year logic may enrich only an unambiguous year.
hero_meta_mapper="$(awk '
  /^internal fun MetaPreview.withHeroMeta\(/ { capturing = 1 }
  capturing && /^}/ { print; exit }
  capturing { print }
' "$META_SOURCE")"
[ -n "$hero_meta_mapper" ] || fail "Could not extract the shared hero mapper."
printf '%s\n' "$hero_meta_mapper" | grep -Fq 'releaseInfo = homeHeroReleaseInfoWithDetails(meta),' ||
  fail "The shared hero mapper must use its single release-info resolver."
hero_release_resolver="$(awk '
  /^internal fun MetaPreview.homeHeroReleaseInfoWithDetails\(/ { capturing = 1 }
  capturing && /^}/ { print; exit }
  capturing { print }
' "$RELEASE_SOURCE")"
[ -n "$hero_release_resolver" ] || fail "Could not extract the shared hero release-info resolver."
printf '%s\n' "$hero_release_resolver" | awk '
  index($0, "val existing = releaseInfo?.takeIf { it.isNotBlank() }") { catalogue = NR; catalogues++ }
  index($0, "?: details?.releaseInfo?.takeIf { it.isNotBlank() }") { details = NR; fallbacks++ }
  END { exit !(catalogues == 1 && fallbacks == 1 && details == catalogue + 1) }
' || fail "The shared hero release resolver must preserve meaningful catalogue information before filling a blank release from details."
printf '%s\n' "$hero_release_resolver" | grep -Fq 'val startYear = (existing?.trim() ?: homeHeroReleaseInfo()).exactHeroReleaseYear() ?: return existing' ||
  fail "The release resolver must preserve explicit spans, ongoing labels and dates."
printf '%s\n' "$hero_release_resolver" | grep -Fq 'if (catalogueStart != null && catalogueStart != startYear) return existing' ||
  fail "The release resolver must not invent a range from conflicting catalogue years."
grep -Fq 'known ended series use authorized last air year without replacing an explicit catalogue span' "$RELEASE_TEST_SOURCE" ||
  fail "The hero release resolver requires an executable ended-series span regression."
grep -Fq 'ambiguous or inconsistent ended years never invent a range' "$RELEASE_TEST_SOURCE" ||
  fail "The hero release resolver requires an executable inconsistent-date regression."
grep -Fq 'blank catalog release falls back to actual detail release' "$UNIT_TEST_SOURCE" ||
  fail "The hero mapper requires an executable blank release regression."
grep -Fq 'blank-only detail genre list cannot erase catalog genres' "$UNIT_TEST_SOURCE" ||
  fail "The hero mapper requires an executable blank genre regression."

# TMDB title language changes must remap presentation without restarting the network effect.
hero_load_effect="$(awk '
  /internal fun HomeHeroMetaLoadEffect\(/ { capturing = 1 }
  capturing && /^}/ { print; exit }
  capturing { print }
' "$META_SOURCE")"
[ -n "$hero_load_effect" ] || fail "Could not extract HomeHeroMetaLoadEffect for owner validation."
printf '%s\n' "$hero_load_effect" | grep -Fq 'LaunchedEffect(itemKeys, ratingSettings, metadataRevision, ownerAvailability)' ||
  fail "Hero metadata loading must depend on stable carousel identities, rating settings, explicit metadata invalidation and current owner readiness."
printf '%s\n' "$hero_load_effect" | grep -Fq 'val metadataRevision by MetaDetailsRepository.metadataRevision.collectAsStateWithLifecycle()' ||
  fail "Hero metadata loading must observe the shared metadata cache lifetime."
printf '%s\n' "$hero_load_effect" | grep -Fq 'val ownerAvailability by MetaDetailsRepository.ownerAvailability.collectAsStateWithLifecycle()' ||
  fail "Hero metadata loading must observe owner availability."
printf '%s\n' "$hero_load_effect" | awk '
  index($0, "LaunchedEffect(itemKeys, ratingSettings, metadataRevision, ownerAvailability)") { effect_seen = 1 }
  effect_seen && index($0, "if (!ownerAvailability.ready) return@LaunchedEffect") { ready_seen = 1 }
  effect_seen && index($0, "HomeHeroMetaRepository.load(") { if (!ready_seen) bad_order = 1; loads++ }
  END { exit !(effect_seen && ready_seen && loads == 1 && !bad_order) }
' || fail "Hero metadata loading must check current owner readiness before its single repository load."
if awk '
  /internal fun HomeHeroMetaLoadEffect\(/ { capturing = 1 }
  capturing && /^}/ { print; exit }
  capturing { print }
' "$META_SOURCE" | grep -Eq 'LaunchedEffect\(items,.*tmdbSettings|LaunchedEffect\(items,.*titleLanguage'; then
  fail "Title-language settings must not restart Home hero metadata network requests."
fi
grep -Fq 'val useOriginalTitle = tmdbSettings.enabled &&' "$META_SOURCE" ||
  fail "Original-title presentation must still observe the current TMDB language preference."
grep -Fq 'remember(items, metas, useOriginalTitle, allowedAddonSources)' "$META_SOURCE" ||
  fail "Changing title language or consented add-on rating sources must remap the hero presentation from cached metadata."
grep -Fq 'item.withHeroMeta(meta, useOriginalTitle, allowedAddonSources)' "$META_SOURCE" ||
  fail "The hero presentation must apply the current title-language and add-on source consent to cached metadata."

# HeroContentBlock is presentation-only; the sole remaining detail fetch in the carousel
# belongs to the explicitly enabled trailer-resolution path.
hero_content_block="$(awk '
  /^private fun HeroContentBlock\(/ { capturing = 1 }
  capturing && /^internal fun homeHeroLayout\(/ { exit }
  capturing { print }
' "$HERO_SOURCE")"
[ -n "$hero_content_block" ] || fail "Could not extract HeroContentBlock for its network ownership check."
if printf '%s\n' "$hero_content_block" | grep -Eq 'MetaDetailsRepository\.(fetch|peek)|detailsState'; then
  fail "HeroContentBlock must not load or inspect detail metadata independently."
fi
if grep -Fq 'MetaDetailsRepository.peek(item.type, item.id)' "$HERO_SOURCE" ||
   grep -Fq 'MetaDetailsRepository.fetch(item.type, item.id)' "$HERO_SOURCE"; then
  fail "The carousel must not separately fetch adjacent-page metadata while prefetching artwork."
fi
[ "$(count_fixed 'MetaDetailsRepository.fetch(currentItem.type, currentItem.id)' "$HERO_SOURCE")" -eq 1 ] ||
  fail "The optional, explicitly gated trailer resolver must retain its independent metadata lookup."

# One stable screen-owned bounded load; the pager may not restart it.
[ "$(count_fixed 'HomeHeroMetaLoadEffect(' "$HOME_SCREEN_SOURCE")" -eq 1 ] ||
  fail "Home must own exactly one carousel metadata loading effect."
[ "$(count_fixed 'HomeHeroMetaLoadEffect(' "$HERO_SOURCE")" -eq 0 ] ||
  fail "The pager must not restart carousel metadata work on each page."
grep -Fq 'HomeHeroMetaLoadEffect(homeUiState.heroItems)' "$HOME_SCREEN_SOURCE" ||
  fail "Home must hydrate the same raw carousel items that it renders."
grep -Fq 'homeSettingsUiState.heroEnabled && animateCollectionGifs && LocalScreenActive.current' "$HOME_SCREEN_SOURCE" ||
  fail "Retained background tabs must not own a carousel metadata load."
grep -Fq 'items.distinctBy(MetaPreview::stableKey).take(HOME_HERO_METADATA_LIMIT)' "$META_SOURCE" ||
  fail "The carousel must deduplicate and explicitly bound its metadata plan."
grep -Fq 'private const val HOME_HERO_METADATA_LIMIT = 8' "$META_SOURCE" ||
  fail "The metadata plan must remain bounded to eight carousel items."
grep -Fq 'private const val DETAILS_FETCH_CONCURRENCY = 4' "$META_SOURCE" ||
  fail "The existing provider admission bound must remain four."
grep -Fq 'ratingOrder = homeHeroState.ratingOrder' "$HOME_SCREEN_SOURCE" ||
  fail "Home must forward the configured rating order to its hero."
grep -Fq 'rememberHomeHeroState(homeUiState.heroItems)' "$HOME_SCREEN_SOURCE" ||
  fail "Home must render the hero from its shared metadata state."

for expected in \
  'catalog synopsis remains preferred' \
  'original title preference is applied without reloading hero metadata' \
  'loaded hero details do not need another lookup' \
  'bounded carousel metadata plan prioritizes first unique cards' \
  'releaseInfo = "2014"' \
  'assertEquals("A detailed synopsis", merged.description)' \
  'assertEquals("2014", merged.releaseInfo)'; do
  grep -Fq "$expected" "$UNIT_TEST_SOURCE" ||
    fail "Home hero metadata regression tests are missing '$expected'."
done

grep -Fq '## 7 December 2026 — consolidate and bound Home hero metadata loading' "$PERFORMANCE_REVIEW" ||
  fail "The performance review must record the visible-window metadata scope and validation boundary."

printf 'PASS: Home hero metadata has one shared loader, preserves display fallbacks, and does not reload for title-language changes.\n'
