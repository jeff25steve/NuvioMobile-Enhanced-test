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
internal fun MetaPreview.withPreferredDetailsProvider(providerKey: String?): MetaPreview {
    val resolvedKey = providerKey?.trim()?.takeIf(String::isNotEmpty)
        ?: return this
    return if (preferredMetaProviderKey.isNullOrBlank()) {
        copy(preferredMetaProviderKey = resolvedKey)
    } else {
        this
    }
}

internal fun MetaPreview.withDisplayedArtworkForDetails(artworkUrl: String?): MetaPreview {
    val resolvedArtworkUrl = artworkUrl?.trim()?.takeIf(String::isNotEmpty) ?: return this
    return if (detailArtworkUrl == resolvedArtworkUrl) this else copy(detailArtworkUrl = resolvedArtworkUrl)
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
    val artworkCandidates = voiceSearchArtworkUrls()
    val primaryArtwork = detailArtworkUrl
        ?.trim()
        ?.takeIf(String::isNotEmpty)
        ?: artworkCandidates.firstOrNull()
    return DetailRoute(
        type = type,
        id = id,
        title = name,
        preferredMetaProviderKey = preferredMetaProviderKey,
        initialArtworkUrl = primaryArtwork,
        initialArtworkFallbackUrls = artworkCandidates.filterNot { it == primaryArtwork },
    )
}
