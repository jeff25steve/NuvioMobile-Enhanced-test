package com.nuvio.app.features.home

import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaExternalRating

data class MetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val posterShape: PosterShape = PosterShape.Poster,
    val description: String? = null,
    val releaseInfo: String? = null,
    val rawReleaseDate: String? = null,
    val popularity: Double? = null,
    val voteCount: Int? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val rawPosterUrl: String? = null,
    val landscapePoster: String? = null,
    val rawLandscapePosterUrl: String? = null,
    val runtime: String? = null,
    val status: String? = null,
    val ageRating: String? = null,
    val language: String? = null,
    val externalRatings: List<MetaExternalRating> = emptyList(),
    /**
     * True when poster artwork is currently overlaid by a custom URL pattern.
     * Keeps original null URLs distinguishable from an item that was never overlaid.
     */
    val customPosterOverlayApplied: Boolean = false,
    val alternateTitles: List<String> = emptyList(),
    /** Non-secret provider pin retained in local home snapshots so voice-search results reopen from the same source. */
    val preferredMetaProviderKey: String? = null,
    /** Originating catalogue provider used as a fallback when a poster is opened from a catalogue. */
    val catalogMetaProviderKey: String? = null,
    /** Artwork selected by the Home card, kept separate from provider poster metadata. */
    val detailArtworkUrl: String? = null,
    /** Alternate artwork URLs supplied to the Home card's built-in fallback request. */
    val detailArtworkFallbackUrls: List<String> = emptyList(),
    /** Transient, consented Home presentation only; never saved or forwarded on navigation. */
    val homeHeroAddonRatings: List<MetaExternalRating> = emptyList(),
)

internal fun metaPreviewStableKey(type: String, id: String): String = "$type:$id"

fun MetaPreview.stableKey(): String = metaPreviewStableKey(type, id)

enum class PosterShape {
    Poster,
    Square,
    Landscape,
}

data class HomeCatalogSection(
    val key: String,
    val title: String,
    val subtitle: String,
    val addonName: String,
    val target: CatalogTarget,
    val items: List<MetaPreview>,
    val availableItemCount: Int = items.size,
    val hasMore: Boolean = false,
    val titleStyle: HomeCatalogTitleStyle = HomeCatalogTitleStyle.DEFAULT,
)

fun HomeCatalogSection.canOpenCatalog(previewLimit: Int): Boolean =
    availableItemCount > previewLimit || hasMore

data class HomeUiState(
    val isLoading: Boolean = false,
    val heroItems: List<MetaPreview> = emptyList(),
    val sections: List<HomeCatalogSection> = emptyList(),
    val errorMessage: String? = null,
)

internal fun shouldShowInitialHomeLoading(
    hasRenderableHomeRows: Boolean,
    addonManifestsLoading: Boolean,
    homeCatalogLoading: Boolean,
    homeSourcesLoaded: Boolean = true,
): Boolean = !hasRenderableHomeRows &&
    (!homeSourcesLoaded || addonManifestsLoading || homeCatalogLoading)

internal fun shouldShowHomeHeroSlot(
    heroEnabled: Boolean,
    hasHeroItems: Boolean,
    isResolvingHeroSources: Boolean,
    hasRenderableHomeRows: Boolean,
): Boolean = heroEnabled && (hasHeroItems || isResolvingHeroSources || hasRenderableHomeRows)

internal data class CatalogRequest(
    val addon: ManagedAddon,
    val catalogId: String,
    val catalogName: String,
    val type: String,
    val supportsPagination: Boolean,
)

/** Resolve only the tapped hero. Two different providers make the fallback ambiguous. */
internal fun List<HomeCatalogSection>.heroDetailsProviderKey(item: MetaPreview): String? {
    val itemKey = item.stableKey()
    var providerKey: String? = null
    for (section in this) {
        val url = (section.target as? CatalogTarget.Addon)?.manifestUrl ?: continue
        if (url.isBlank() || section.items.none { it.stableKey() == itemKey }) continue

        val key = voiceSearchProviderKey(url)
        if (providerKey != null && providerKey != key) return null
        providerKey = key
    }
    return providerKey
}
