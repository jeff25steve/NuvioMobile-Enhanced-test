#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
META_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeHeroMetaRepository.kt"
HERO_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroSection.kt"
HOME_SCREEN_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeScreen.kt"
HERO_COMPONENT_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroSection.kt"
UNIT_TEST_SOURCE="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeHeroMetaRepositoryTest.kt"
PERFORMANCE_REVIEW="$ROOT_DIR/docs/engineering/android-startup-critical-path-review.md"

for source in "$META_SOURCE" "$HERO_SOURCE" "$HOME_SCREEN_SOURCE" "$HERO_COMPONENT_SOURCE" "$UNIT_TEST_SOURCE" "$PERFORMANCE_REVIEW"; do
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
[ "$(count_fixed 'MetaDetailsRepository.fetch(type = item.type, id = item.id)' "$META_SOURCE")" -eq 1 ] ||
  fail "Home hero metadata must have exactly one centralized MetaDetailsRepository fetch path."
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
grep -Fq 'releaseInfo = releaseInfo ?: details?.releaseInfo' "$META_SOURCE" ||
  fail "The shared hero mapper must retain the previous release-information fallback."

# TMDB title language changes must remap presentation without restarting the network effect.
grep -Fq 'LaunchedEffect(itemKeys, retainedItemKeys, ratingSettings, metadataRevision)' "$META_SOURCE" ||
  fail "Hero metadata loading must depend on visible/retained carousel identities, rating settings and explicit metadata invalidation."
grep -Fq 'val metadataRevision by MetaDetailsRepository.metadataRevision.collectAsStateWithLifecycle()' "$META_SOURCE" ||
  fail "Hero metadata loading must observe the shared metadata cache lifetime."
if awk '
  /internal fun HomeHeroMetaLoadEffect\(/ { capturing = 1 }
  capturing && /^}/ { print; exit }
  capturing { print }
' "$META_SOURCE" | grep -Eq 'LaunchedEffect\(items,.*tmdbSettings|LaunchedEffect\(items,.*titleLanguage'; then
  fail "Title-language settings must not restart Home hero metadata network requests."
fi
grep -Fq 'val useOriginalTitle = tmdbSettings.enabled &&' "$META_SOURCE" ||
  fail "Original-title presentation must still observe the current TMDB language preference."
grep -Fq 'remember(items, metas, useOriginalTitle)' "$META_SOURCE" ||
  fail "Changing title language must remap the hero presentation from cached metadata."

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

# Home must load and render the same shared hero repository state.
[ "$(count_fixed 'HomeHeroMetaLoadEffect(' "$HERO_SOURCE")" -eq 1 ] ||
  fail "The Home hero must own one shared metadata loading effect."
grep -Fq 'heroVisiblePageIndexes(currentPage, items.size)' "$HERO_SOURCE" ||
  fail "Home hero metadata loading must follow the rendered previous/current/next page window."
grep -Fq 'retainedItems = items' "$HERO_SOURCE" ||
  fail "The Home hero metadata cache must retain off-window carousel item metadata."
grep -Fq 'distinctBy(MetaPreview::stableKey)' "$HERO_SOURCE" ||
  fail "A carousel item repeated on both sides of a two-item pager must only load once."
if grep -Fq 'HomeHeroMetaLoadEffect(homeUiState.heroItems)' "$HOME_SCREEN_SOURCE"; then
  fail "HomeScreen must not prefetch details for the entire carousel outside the visible window."
fi
grep -Fq 'rememberHomeHeroState(homeUiState.heroItems)' "$HOME_SCREEN_SOURCE" ||
  fail "Home must render the hero from its shared metadata state."

for expected in \
  'catalog synopsis remains preferred' \
  'original title preference is applied without reloading hero metadata' \
  'loaded hero details do not need another lookup' \
  'releaseInfo = "2014"' \
  'assertEquals("A detailed synopsis", merged.description)' \
  'assertEquals("2014", merged.releaseInfo)'; do
  grep -Fq "$expected" "$UNIT_TEST_SOURCE" ||
    fail "Home hero metadata regression tests are missing '$expected'."
done

grep -Fq '## 7 December 2026 — consolidate and bound Home hero metadata loading' "$PERFORMANCE_REVIEW" ||
  fail "The performance review must record the visible-window metadata scope and validation boundary."

printf 'PASS: Home hero metadata has one shared loader, preserves display fallbacks, and does not reload for title-language changes.\n'
