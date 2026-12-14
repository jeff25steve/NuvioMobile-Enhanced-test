package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.addons.voiceSearchProviderKey

internal data class MetaDetailsManifestCandidate(
    val manifest: AddonManifest,
    val requestedId: String,
)

/**
 * Keeps voice-search preference and poster provenance as separate routing signals.
 *
 * A voice-search provider remains first when explicitly selected. For ordinary poster opens,
 * non-catalogue providers are queried with the resolved ID first; only the add-on that supplied
 * the catalogue poster may use the original catalogue ID, and it remains a fallback candidate.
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
        val requestedId = when {
            // Voice search explicitly selected this provider. Keep its original-ID compatibility
            // even when an IMDb mapping exists; the provider may not advertise the resolved ID.
            preferredKey != null && providerKey == preferredKey ->
                listOf(originalId, resolvedId).distinct().firstOrNull { id ->
                    manifest.supportsResource("meta", type, id)
                }
            isCatalogProvider ->
                listOf(originalId, resolvedId).distinct().firstOrNull { id ->
                    manifest.supportsResource("meta", type, id)
                }
            else -> resolvedId.takeIf { id -> manifest.supportsResource("meta", type, id) }
        } ?: return@mapNotNull null
        MetaDetailsManifestCandidate(manifest, requestedId)
    }

    val preferredCandidates = if (preferredKey == null) {
        emptyList()
    } else {
        candidates.filter { it.manifest.voiceSearchProviderKey() == preferredKey }
    }
    val remainingCandidates = candidates.filterNot { candidate ->
        preferredKey != null && candidate.manifest.voiceSearchProviderKey() == preferredKey
    }
    val catalogFallbacks = if (catalogKey == null) {
        emptyList()
    } else {
        remainingCandidates.filter { it.manifest.voiceSearchProviderKey() == catalogKey }
    }
    val resolvedIdCandidates = remainingCandidates.filterNot { candidate ->
        catalogKey != null && candidate.manifest.voiceSearchProviderKey() == catalogKey
    }

    return preferredCandidates + resolvedIdCandidates + catalogFallbacks
}
