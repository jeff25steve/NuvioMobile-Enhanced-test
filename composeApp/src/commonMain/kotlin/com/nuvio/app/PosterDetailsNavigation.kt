package com.nuvio.app

import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.voice.voiceSearchArtworkUrls
import com.nuvio.app.navigation.DetailRoute

/**
 * Preserves the metadata source that supplied a poster so its detail page resolves against
 * the same add-on that voice search would pin for that result.
 */
internal fun MetaPreview.withResolvedDetailId(resolvedId: String): MetaPreview {
    val normalizedId = resolvedId.trim().takeIf(String::isNotEmpty) ?: return this
    return if (normalizedId == id) this else copy(id = normalizedId)
}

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

internal fun MetaPreview.withCatalogDetailsProvider(target: CatalogTarget?): MetaPreview {
    val providerKey = (target as? CatalogTarget.Addon)
        ?.manifestUrl
        ?.takeIf(String::isNotBlank)
        ?.let(::voiceSearchProviderKey)
    return withPreferredDetailsProvider(providerKey)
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
        initialArtworkUrl = artworkCandidates.firstOrNull(),
        initialArtworkFallbackUrls = artworkCandidates.drop(1),
    )
}
