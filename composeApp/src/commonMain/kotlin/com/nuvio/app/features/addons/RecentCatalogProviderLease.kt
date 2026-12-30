package com.nuvio.app.features.addons

/** Exact configured catalogue URLs are ephemeral authority, never diagnostic text. */
internal class RecentCatalogProviderLease(
    private val addons: List<ManagedAddon>,
    private val current: () -> Boolean,
) {
    internal val manifestUrls: Set<String> = addons.mapTo(mutableSetOf(), ManagedAddon::manifestUrl)

    // A prior owner's Home definition list can arrive after selection. The URL
    // must still advertise this exact currently configured, unfiltered catalog.
    fun allowsCatalog(manifestUrl: String, type: String, catalogId: String, homeKey: String): Boolean =
        addons.any { addon ->
            val manifest = addon.manifest ?: return@any false
            addon.enabled && addon.manifestUrl == manifestUrl && manifest.transportUrl == manifestUrl &&
                homeKey == "${manifest.id}:$type:$catalogId" &&
                manifest.catalogs.any { catalog ->
                    catalog.type == type && catalog.id == catalogId && catalog.extra.none { it.isRequired }
                }
        }

    fun isCurrent(): Boolean = current()
    override fun toString(): String = "RecentCatalogProviderLease"
}
