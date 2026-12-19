package com.nuvio.app

import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.voice.voiceSearchArtworkUrls
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.AppRoute

/**
 * Keeps voice-search source preference separate from the catalogue provider that supplied a poster.
 * Catalogue providers remain available as a metadata fallback without displacing richer providers.
 */
internal fun MetaPreview.withPreferredDetailsProvider(providerKey: String?): MetaPreview {
    val resolvedKey = providerKey?.trim()?.takeIf(String::isNotEmpty)
        ?: return this
    return if (preferredMetaProviderKey.isNullOrBlank()) {
        copy(preferredMetaProviderKey = resolvedKey)
    } else {
        this
    }
}

internal fun MetaPreview.withDisplayedArtworkForDetails(
    artworkUrl: String?,
    fallbackArtworkUrls: List<String> = emptyList(),
): MetaPreview {
    val artworkCandidates = (listOfNotNull(artworkUrl) + fallbackArtworkUrls)
        .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        .distinct()
    val resolvedArtworkUrl = artworkCandidates.firstOrNull() ?: return this
    val resolvedFallbacks = artworkCandidates.drop(1)
    return if (
        detailArtworkUrl == resolvedArtworkUrl &&
        detailArtworkFallbackUrls == resolvedFallbacks
    ) {
        this
    } else {
        copy(
            detailArtworkUrl = resolvedArtworkUrl,
            detailArtworkFallbackUrls = resolvedFallbacks,
        )
    }
}

internal fun MetaPreview.withCatalogDetailsProviderKey(
    providerKey: String?,
    overwriteExisting: Boolean = false,
): MetaPreview {
    val resolvedKey = providerKey?.trim()?.takeIf(String::isNotEmpty) ?: return this
    if (!overwriteExisting && !catalogMetaProviderKey.isNullOrBlank()) return this
    return if (catalogMetaProviderKey == resolvedKey) this else copy(catalogMetaProviderKey = resolvedKey)
}

internal fun MetaPreview.withCatalogDetailsProvider(target: CatalogTarget?): MetaPreview {
    val providerKey = (target as? CatalogTarget.Addon)
        ?.manifestUrl
        ?.takeIf(String::isNotBlank)
        ?.let(::voiceSearchProviderKey)
    return withCatalogDetailsProviderKey(providerKey, overwriteExisting = true)
}
/** The same detail destination and artwork handoff are shared by voice and poster opens. */
internal fun MetaPreview.toDetailRoute(): DetailRoute {
    // The card-selected URL and its fallback chain take priority over generic metadata art.
    val artworkCandidates = (
        listOfNotNull(detailArtworkUrl) +
            detailArtworkFallbackUrls +
            voiceSearchArtworkUrls()
        )
        .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        .distinct()
        .take(8)
    return DetailRoute(
        type = type,
        id = id,
        title = name,
        preferredMetaProviderKey = preferredMetaProviderKey,
        catalogMetaProviderKey = catalogMetaProviderKey,
        initialArtworkUrl = artworkCandidates.firstOrNull(),
        initialArtworkFallbackUrls = artworkCandidates.drop(1),
    )
}


internal fun prefetchMetaForRoute(
    route: AppRoute,
    prefetch: (DetailRoute) -> Unit,
) {
    if (route is DetailRoute) prefetch(route)
}
