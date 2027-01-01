package com.nuvio.app.features.addons

import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.MetadataProfileRowKey
import com.nuvio.app.features.details.metadataProfileRowKey
import com.nuvio.app.features.profiles.NuvioProfile

private val tmdbPersonRequest = Regex("tmdb:[1-9][0-9]{0,9}")

internal fun isAddonPersonMetaRequest(id: String): Boolean =
    tmdbPersonRequest.matches(id) && (id.substringAfter(':').toIntOrNull() ?: 0) > 0

internal fun supportsPersonMetaRequest(manifest: AddonManifest, requestId: String): Boolean =
    isAddonPersonMetaRequest(requestId) && manifest.resources.any { resource ->
        resource.name == "meta" && "person" in resource.types &&
            resource.idPrefixes.any { prefix -> prefix.isNotEmpty() && requestId.startsWith(prefix) }
    }

/** Only an explicitly advertised, enabled person metadata resource is eligible. */
internal fun selectPersonMetaAddon(
    addons: List<ManagedAddon>,
    requestId: String,
    preferredProviderKey: String?,
): ManagedAddon? {
    if (!isAddonPersonMetaRequest(requestId)) return null
    val candidates = addons.filter { addon ->
        val manifest = addon.manifest
        addon.enabled && manifest != null && manifest.transportUrl == addon.manifestUrl &&
            supportsPersonMetaRequest(manifest, requestId)
    }
    val preferred = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty)
    return candidates.firstOrNull { preferred != null && it.manifest?.voiceSearchProviderKey() == preferred }
        ?: candidates.firstOrNull()
}

/** One installed add-on instance, captured under its profile operation gate. Never log the URL. */
internal class AddonPersonMetaLease(
    val manifest: AddonManifest,
    private val current: () -> Boolean,
) {
    fun isCurrent(): Boolean = current()
    override fun toString(): String = "AddonPersonMetaLease"
}

/** Exact current effective add-on profile row, never a reusable numeric slot alone. */
internal fun exactAddonPersonEffectiveRow(
    active: NuvioProfile?,
    profiles: List<NuvioProfile>,
    profileId: Int,
): MetadataProfileRowKey? {
    val effective = profiles.singleOrNull { it.profileIndex == profileId } ?: return null
    if (active == null || effective.id.isBlank() || effective.userId.isBlank() ||
        active.userId != effective.userId
    ) return null
    return metadataProfileRowKey(effective)
}

/** Ownership of one genuinely loaded installed-URL snapshot, not an already initialized fast path. */
internal class AddonPersonSnapshotOwner private constructor(
    private val owner: MetadataAccessOwner,
    private val effectiveRow: Any,
    private val currentEffectiveRow: () -> Any?,
) {
    fun isCurrent(): Boolean =
        owner.readIfCurrent { currentEffectiveRow() == effectiveRow } == true

    /** Compare only the opaque launch identity, never a reusable numeric profile slot. */
    fun matchesOwnerKey(key: Any): Boolean = owner.key == key

    /** Enter the existing account/profile fence before an add-on operation gate. */
    fun runIfCurrent(action: () -> Unit): Boolean =
        owner.readIfCurrent {
            if (currentEffectiveRow() != effectiveRow) false
            else {
                action()
                true
            }
        } == true

    override fun toString(): String = "AddonPersonSnapshotOwner"

    companion object {
        fun capture(owner: MetadataAccessOwner?, currentEffectiveRow: () -> Any?): AddonPersonSnapshotOwner? {
            val row = owner?.readIfCurrent(currentEffectiveRow) ?: return null
            return AddonPersonSnapshotOwner(owner, row, currentEffectiveRow)
        }
    }
}

/** No new provider URL can be admitted solely because a reused numeric slot changed its in-memory list. */
internal class AddonPersonSnapshot(
    val owner: AddonPersonSnapshotOwner,
    installedUrls: Collection<String>,
) {
    private val urls = installedUrls.toSet()
    fun includes(addon: ManagedAddon): Boolean = addon.manifestUrl in urls
    override fun toString(): String = "AddonPersonSnapshot"
}
