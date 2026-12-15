package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.addons.voiceSearchProviderKey

internal data class MetaDetailsManifestCandidate(
    val manifest: AddonManifest,
    val requestedId: String,
)

/**
 * Uses the resolved identity for normal metadata providers. The originating catalog addon may
 * retain its original ID, while an explicitly preferred provider may use that ID only when it
 * cannot handle the resolved identity. The catalog addon remains the final fallback unless it
 * is itself explicitly preferred.
 */
internal fun buildMetaDetailsManifestCandidates(
    manifests: List<AddonManifest>,
    type: String,
    originalId: String,
    resolvedId: String,
    preferredProviderKey: String?,
    catalogProviderKey: String? = null,
): List<MetaDetailsManifestCandidate> {
    val preferredKey = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty)
    val catalogKey = catalogProviderKey?.trim()?.takeIf(String::isNotEmpty)
    val candidates = manifests.mapNotNull { manifest ->
        val providerKey = manifest.voiceSearchProviderKey()
        val isCatalogProvider = catalogKey != null && providerKey == catalogKey
        val isPreferredProvider = preferredKey != null && providerKey == preferredKey
        val requestedId = when {
            isCatalogProvider && !isPreferredProvider &&
                manifest.supportsResource("meta", type, originalId) -> originalId
            manifest.supportsResource("meta", type, resolvedId) -> resolvedId
            (isCatalogProvider || isPreferredProvider || resolvedId == originalId) &&
                manifest.supportsResource("meta", type, originalId) -> originalId
            else -> null
        } ?: return@mapNotNull null
        MetaDetailsManifestCandidate(manifest, requestedId)
    }
    if (preferredKey == null && catalogKey == null) return candidates
    return candidates.sortedBy { candidate ->
        val providerKey = candidate.manifest.voiceSearchProviderKey()
        when {
            preferredKey != null && providerKey == preferredKey -> 0
            catalogKey != null && providerKey == catalogKey -> 2
            else -> 1
        }
    }
}
