package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.addons.voiceSearchProviderKey

internal data class MetaDetailsManifestCandidate(
    val manifest: AddonManifest,
    val requestedId: String,
)

/**
 * Keeps each add-on's catalog identity intact. A TMDB-to-IMDb mapping is useful for providers
 * that advertise IMDb IDs, but must never replace the original ID for the add-on that supplied
 * the catalog item.
 */
internal fun buildMetaDetailsManifestCandidates(
    manifests: List<AddonManifest>,
    type: String,
    originalId: String,
    resolvedId: String,
    preferredProviderKey: String?,
): List<MetaDetailsManifestCandidate> {
    val lookupIds = listOf(originalId, resolvedId).distinct()
    val candidates = manifests.mapNotNull { manifest ->
        val requestedId = lookupIds.firstOrNull { id ->
            manifest.supportsResource("meta", type, id)
        } ?: return@mapNotNull null
        MetaDetailsManifestCandidate(manifest, requestedId)
    }
    val preferredKey = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty)
        ?: return candidates
    return candidates.sortedBy { candidate ->
        if (candidate.manifest.voiceSearchProviderKey() == preferredKey) 0 else 1
    }
}
