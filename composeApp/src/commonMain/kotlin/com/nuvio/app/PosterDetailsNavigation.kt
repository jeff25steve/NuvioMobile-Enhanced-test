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

internal fun MetaPreview.withCatalogDetailsProvider(target: CatalogTarget?): MetaPreview {
    val providerKey = (target as? CatalogTarget.Addon)
        ?.manifestUrl
        ?.takeIf(String::isNotBlank)
        ?.let(::voiceSearchProviderKey)
    return withPreferredDetailsProvider(providerKey)
}

/** The same detail destination and first-artwork handoff are shared by voice and poster opens. */
internal fun MetaPreview.toDetailRoute(): DetailRoute = DetailRoute(
    type = type,
    id = id,
    title = name,
    preferredMetaProviderKey = preferredMetaProviderKey,
    initialArtworkUrl = voiceSearchArtworkUrls().firstOrNull(),
)
