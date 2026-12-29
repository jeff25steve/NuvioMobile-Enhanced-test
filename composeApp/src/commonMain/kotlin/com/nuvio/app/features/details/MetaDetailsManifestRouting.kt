package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.addons.voiceSearchProviderKey
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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

/** A failed native TMDB route may recover through a verified public IMDb bridge.
 * Caller owns visible-screen policy and the resolver's credential/privacy checks.
 * Preserve routing order, never retry an exact transport/ID pair, and stop
 * between asynchronous stages when the original metadata owner is retired.
 */
internal data class NativeMetaRecovery<T>(
    val resolvedId: String,
    val candidates: List<MetaDetailsManifestCandidate>,
    val result: T?,
)

internal suspend fun <T> recoverFailedNativeMeta(
    originalId: String,
    lookupId: String,
    savedOffline: Boolean,
    attempted: List<MetaDetailsManifestCandidate>,
    isCurrent: () -> Boolean,
    resolve: suspend () -> String?,
    find: suspend (String) -> List<MetaDetailsManifestCandidate>,
    fetch: suspend (List<MetaDetailsManifestCandidate>, String) -> T?,
): NativeMetaRecovery<T>? {
    if (savedOffline || originalId != lookupId || !originalId.startsWith("tmdb:") || !isCurrent()) return null
    currentCoroutineContext().ensureActive()
    val mapped = resolve()
    currentCoroutineContext().ensureActive()
    if (mapped == null || mapped == originalId || !isCurrent()) return null
    val seen = attempted.mapTo(mutableSetOf()) { it.manifest.transportUrl to it.requestedId }
    val candidates = find(mapped).filter { seen.add(it.manifest.transportUrl to it.requestedId) }
    currentCoroutineContext().ensureActive()
    if (candidates.isEmpty() || !isCurrent()) return null
    val result = fetch(candidates, mapped)
    currentCoroutineContext().ensureActive()
    return NativeMetaRecovery(mapped, candidates, result).takeIf { isCurrent() }
}
