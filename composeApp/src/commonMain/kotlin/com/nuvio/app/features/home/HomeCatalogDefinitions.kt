package com.nuvio.app.features.home

import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.core.i18n.localizedMediaTypeLabelSuspending
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.servers.ServerCatalog
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_catalog_default_title
import org.jetbrains.compose.resources.getString

data class HomeCatalogDefinition(
    val key: String,
    val defaultTitle: String,
    val catalogName: String,
    val addonName: String,
    val manifestUrl: String,
    val type: String,
    val catalogId: String,
    val supportsPagination: Boolean,
    val descriptorSignature: String,
    val serverConnectionId: String? = null,
) {
    val cacheKey: String = "$key|$descriptorSignature"

    fun titleFor(showCatalogType: Boolean): String =
        if (showCatalogType) defaultTitle else catalogName
}

fun buildAddonCatalogRefreshSignature(addons: List<ManagedAddon>): List<String> =
    addons.enabledAddons().map { addon ->
        val signature = CatalogDescriptorSignature()
        signature.addAddon(addon)
        addon.manifest?.let { manifest ->
            signature.addManifest(manifest)
            manifest.catalogs.forEach(signature::addCatalog)
        }
        signature.value()
    }.sorted()

suspend fun buildHomeCatalogDefinitions(addons: List<ManagedAddon>): List<HomeCatalogDefinition> {
    val definitions = mutableListOf<HomeCatalogDefinition>()
    val seenKeys = HashSet<String>()
    for (addon in addons.enabledAddons()) {
        val manifest = addon.manifest ?: continue
        var prefix: CatalogDescriptorSignature? = null
        for (catalog in manifest.catalogs) {
            if (catalog.extra.any { it.isRequired }) continue
            val key = "${manifest.id}:${catalog.type}:${catalog.id}"
            if (!seenKeys.add(key)) continue
            if (prefix == null) {
                prefix = CatalogDescriptorSignature().apply {
                    // Refresh/error presentation is not catalogue identity. Canonicalizing
                    // these two fields to their settled values preserves existing successful
                    // snapshot keys while an unchanged manifest is being refreshed.
                    addAddon(addon, includeRefreshStatus = false)
                    addManifest(manifest)
                }
            }
            val mediaTypeLabel = localizedMediaTypeLabelSuspending(catalog.type)
            val defaultTitle = getString(
                Res.string.home_catalog_default_title,
                catalog.name,
                mediaTypeLabel,
            )
            definitions += HomeCatalogDefinition(
                key = key,
                defaultTitle = defaultTitle,
                catalogName = catalog.name,
                addonName = addon.displayTitle,
                manifestUrl = addon.manifestUrl,
                type = catalog.type,
                catalogId = catalog.id,
                supportsPagination = catalog.supportsPagination(),
                descriptorSignature = prefix.signatureFor(catalog),
            )
        }
    }
    return definitions + ServerCatalog.homeDefinitions()
}

private class CatalogDescriptorSignature(private var hash: Long = -3750763034362895579L) {
    // Fork the state before adding the catalog. A sibling's fields must never
    // become part of this row's cache identity.
    fun signatureFor(catalog: AddonCatalog): String =
        CatalogDescriptorSignature(hash).apply { addCatalog(catalog) }.value()

    fun add(value: String?) {
        val text = value.orEmpty()
        mix(text.length)
        text.forEach { character -> mix(character.code) }
    }

    fun add(value: Boolean) {
        mix(if (value) 1 else 0)
    }

    fun add(value: Int?) {
        mix(value ?: Int.MIN_VALUE)
    }

    fun addAddon(addon: ManagedAddon, includeRefreshStatus: Boolean = true) {
        add(addon.userSetName)
        add(addon.enabled)
        add(includeRefreshStatus && addon.isRefreshing)
        add(if (includeRefreshStatus) addon.errorMessage else null)
        add(addon.manifestUrl)
    }

    fun addManifest(manifest: AddonManifest) {
        add(manifest.id)
        add(manifest.name)
        add(manifest.version)
        add(manifest.description)
        add(manifest.logoUrl)
        add(manifest.transportUrl)
        manifest.types.forEach(::add)
        manifest.idPrefixes.forEach(::add)
        manifest.resources.forEach { resource ->
            add(resource.name)
            resource.types.forEach(::add)
            resource.idPrefixes.forEach(::add)
        }
        add(manifest.behaviorHints.configurable)
        add(manifest.behaviorHints.configurationRequired)
        add(manifest.behaviorHints.adult)
        add(manifest.behaviorHints.p2p)
    }

    fun addCatalog(catalog: AddonCatalog) {
        add(catalog.type)
        add(catalog.id)
        add(catalog.name)
        add(catalog.supportsPagination())
        catalog.extra.forEach { extra ->
            add(extra.name)
            add(extra.isRequired)
            extra.options.forEach(::add)
            add(extra.optionsLimit)
        }
    }

    fun value(): String = hash.toULong().toString(16)

    private fun mix(value: Int) {
        hash = (hash xor value.toLong()) * 1099511628211L
    }
}

internal fun String.displayLabel(): String = localizedMediaTypeLabel(this)
