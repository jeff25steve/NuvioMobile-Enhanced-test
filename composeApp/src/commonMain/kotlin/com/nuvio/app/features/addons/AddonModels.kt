package com.nuvio.app.features.addons

import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.generic_addon
import org.jetbrains.compose.resources.getString

data class AddonManifest(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val logoUrl: String? = null,
    val resources: List<AddonResource>,
    val types: List<String>,
    val idPrefixes: List<String> = emptyList(),
    val catalogs: List<AddonCatalog> = emptyList(),
    val behaviorHints: AddonBehaviorHints = AddonBehaviorHints(),
    val transportUrl: String,
) {
    /** Stable for this installed manifest snapshot; carries no URL or credential bytes. */
    internal val streamSearchToken = Any()
}

data class AddonResource(
    val name: String,
    val types: List<String>,
    val idPrefixes: List<String> = emptyList(),
)

/**
 * Stable, non-secret identity for a configured add-on instance. Manifest IDs alone are not
 * guaranteed unique across independently configured providers; the transport URL hash keeps
 * two instances distinct without placing credentials or raw URLs in navigation state.
 */
fun voiceSearchProviderKey(transportUrl: String): String {
    var hash = -3_750_763_033_460_289_579L // FNV-1a 64-bit offset basis
    for (character in transportUrl) {
        hash = (hash xor character.code.toLong()) * 1_099_511_628_211L
    }
    return hash.toULong().toString(16)
}

fun AddonManifest.voiceSearchProviderKey(): String = voiceSearchProviderKey(transportUrl)

/**
 * Keeps the catalog/voice provider first without excluding other compatible metadata providers.
 * Catalog and meta are separate Stremio resources, so a catalog provider may not be able to
 * resolve every item that it lists.
 */
internal fun List<AddonManifest>.prioritizeMetaManifestsForVoiceSearchProvider(
    preferredProviderKey: String?,
): List<AddonManifest> {
    val key = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty) ?: return this
    val (preferred, fallback) = partition { manifest -> manifest.voiceSearchProviderKey() == key }
    return preferred + fallback
}

fun AddonManifest.supportsResource(name: String, type: String, id: String): Boolean =
    resources.any { resource ->
        resource.name == name &&
            resource.types.contains(type) &&
            (resource.idPrefixes.isEmpty() || resource.idPrefixes.any { id.startsWith(it) })
    }

internal const val ADDON_PLAYER_RESOURCE = "player"
internal const val ADDON_LIBRARY_RESOURCE = "library"

val AddonManifest.isTrackingAddon: Boolean
    get() = resources.any { resource ->
        resource.name == ADDON_PLAYER_RESOURCE || resource.name == ADDON_LIBRARY_RESOURCE
    }

data class AddonCatalog(
    val type: String,
    val id: String,
    val name: String,
    val extra: List<AddonExtraProperty> = emptyList(),
    val idPrefixes: List<String> = emptyList(),
    val similarExtrasValid: Boolean = true,
)

data class AddonExtraProperty(
    val name: String,
    val isRequired: Boolean = false,
    val options: List<String> = emptyList(),
    val optionsLimit: Int? = null,
)

data class AddonBehaviorHints(
    val configurable: Boolean = false,
    val configurationRequired: Boolean = false,
    val adult: Boolean = false,
    val p2p: Boolean = false,
)

data class ManagedAddon(
    val manifestUrl: String,
    val manifest: AddonManifest? = null,
    val userSetName: String? = null,
    val enabled: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
) {
    internal var streamSearchPresentationToken = Any()
        private set

    /**
     * Called on a fresh repository row before publication. Harmless refresh/status copies
     * retain the exact searchable instance; a changed display name or source URL does not.
     * The issued token contains no user label or URL and never mutates after publication.
     */
    internal fun withStableStreamSearchIdentityFrom(previous: ManagedAddon): ManagedAddon {
        if (this === previous) return this
        val current = if (manifest == previous.manifest && manifest !== previous.manifest) {
            copy(manifest = previous.manifest)
        } else this
        fun label(row: ManagedAddon): String? =
            row.userSetName?.takeIf { it.isNotBlank() && it != row.manifest?.name } ?: row.manifest?.name
        if (current.manifestUrl == previous.manifestUrl && label(current) == label(previous)) {
            current.streamSearchPresentationToken = previous.streamSearchPresentationToken
        }
        return current
    }

    val isActive: Boolean
        get() = enabled && manifest != null

    val displayTitle: String
        get() = userSetName?.takeIf { it.isNotBlank() && it != manifest?.name }
            ?: manifest?.name
            ?: manifestUrl.substringBefore("?").substringAfterLast("/").ifBlank {
                runBlocking { getString(Res.string.generic_addon) }
            }
}

data class AddonsUiState(
    val addons: List<ManagedAddon> = emptyList(),
)

data class AddonOverview(
    val totalAddons: Int,
    val activeAddons: Int,
    val totalCatalogs: Int,
)

internal fun List<ManagedAddon>.toOverview(): AddonOverview =
    AddonOverview(
        totalAddons = size,
        activeAddons = count { it.isActive },
        totalCatalogs = filter { it.enabled }.sumOf { it.manifest?.catalogs?.size ?: 0 },
    )

internal fun List<ManagedAddon>.enabledAddons(): List<ManagedAddon> =
    filter { it.enabled }

internal fun List<ManagedAddon>.hasPendingEnabledManifests(): Boolean =
    any { addon -> addon.enabled && addon.isRefreshing }

internal fun List<ManagedAddon>.isWaitingForFirstEnabledManifest(): Boolean {
    val enabledAddons = enabledAddons()
    return enabledAddons.isNotEmpty() &&
        enabledAddons.none { addon -> addon.manifest != null } &&
        enabledAddons.any { addon -> addon.isRefreshing }
}

internal fun List<ManagedAddon>.firstEnabledManifestError(): String? =
    asSequence()
        .filter { addon -> addon.enabled && addon.manifest == null }
        .mapNotNull { addon -> addon.errorMessage?.takeIf(String::isNotBlank) }
        .firstOrNull()

sealed interface AddAddonResult {
    data class Success(val manifest: AddonManifest) : AddAddonResult
    data class TrackingConsentRequired(val manifest: AddonManifest) : AddAddonResult
    data class Error(val message: String) : AddAddonResult
}

