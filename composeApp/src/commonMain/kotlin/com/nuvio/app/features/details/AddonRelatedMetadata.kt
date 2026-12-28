package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonPersonMetaLease
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.encodeAddonPathSegment
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.addons.isEligibleSimilarTitleId
import com.nuvio.app.features.addons.parseAddonSimilarCatalog
import com.nuvio.app.features.addons.similarCatalogFor
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The selected title's existing route wins if advertised; verified IMDb is the only alternate. */
internal fun MetaDetails.exactAddonRelatedSeeds(requestId: String): List<String> {
    fun canonicalImdb(value: String): String? = value.trim().removePrefix("imdb:")
        .takeIf { it.startsWith("tt") && isEligibleSimilarTitleId(type, it) }
    val imdbClaims = listOfNotNull(id, imdbId, requestId).mapNotNull(::canonicalImdb).distinct()
    if (imdbClaims.size > 1) return emptyList()
    if (id != requestId && ':' in id && ':' in requestId &&
        id.substringBefore(':') == requestId.substringBefore(':') &&
        isEligibleSimilarTitleId(type, id) && isEligibleSimilarTitleId(type, requestId)) return emptyList()
    return listOfNotNull(id, publicTitleId(requestId)).distinct().filter { isEligibleSimilarTitleId(type, it) }
}

internal fun MetaDetails.exactAddonRelatedExclusions(requestId: String): Set<String> =
    setOfNotNull(id, publicTitleId(requestId))

private const val SIMILAR_MAX_BYTES = 524_288
private const val SIMILAR_TIMEOUT_MS = 2_500L

/** Kept only in the current request coroutine, never persisted or retained in MetaDetails. */
internal class AddonRelatedResult(
    val items: List<MetaPreview>,
    val exactTitleId: String,
    private val current: () -> Boolean,
) {
    fun isCurrent(): Boolean = current()
    override fun toString(): String = "AddonRelatedResult"
}

/** Optional visible-title request only, with no automatic provider cascade, redirect or paging. */
internal object AddonRelatedMetadata {
    fun allowed(): Boolean {
        val settings = TmdbSettingsRepository.snapshot()
        return settings.useMoreLikeThis && OpenMetadata.enabled(settings)
    }

    fun hasEligibleSource(type: String, exactTitleIds: List<String>): Boolean =
        allowed() && firstEligibleSimilarLease(type, exactTitleIds, ::allowed, AddonRepository::captureSimilarCatalogLease) != null

    suspend fun fetch(
        type: String,
        exactTitleIds: List<String>,
        excludedIds: Set<String>,
        owner: MetadataAccessOwner,
        isCurrentRequest: () -> Boolean,
    ): AddonRelatedResult? = loadAddonSimilarCatalog(
        type = type,
        exactTitleIds = exactTitleIds,
        excludedIds = excludedIds,
        owner = owner,
        allowed = { isCurrentRequest() && allowed() },
        capture = AddonRepository::captureSimilarCatalogLease,
        load = { manifest, catalog, id, admission ->
            val response = httpRequestRaw(
                method = "GET",
                url = buildAddonResourceUrl(
                    manifest.transportUrl, "catalog", catalog.type, catalog.id,
                    "similar=${id.encodeAddonPathSegment()}",
                ),
                headers = mapOf("Accept" to "application/json"),
                body = "",
                followRedirects = false,
                maxResponseBodyBytes = SIMILAR_MAX_BYTES,
                admitBeforeExecute = admission,
            )
            response.body.takeIf { response.status == 200 && !it.endsWith("\n...[truncated]") }
        },
    )
}

/** At most two already verified identities; selection is local only, never a request cascade. */
private class SimilarLeaseSelection(val titleId: String, val lease: AddonPersonMetaLease, val catalog: AddonCatalog)
private fun firstEligibleSimilarLease(
    type: String,
    exactTitleIds: List<String>,
    permitted: () -> Boolean,
    capture: (String, String) -> AddonPersonMetaLease?,
): SimilarLeaseSelection? {
    for (id in exactTitleIds.distinct().take(2)) {
        if (!permitted()) return null
        if (!isEligibleSimilarTitleId(type, id)) continue
        val lease = capture(type, id) ?: continue
        val catalog = lease.manifest.similarCatalogFor(type, id) ?: continue
        if (!permitted() || !lease.isCurrent()) return null
        return SimilarLeaseSelection(id, lease, catalog)
    }
    return null
}

internal suspend fun loadAddonSimilarCatalog(
    type: String,
    exactTitleIds: List<String>,
    excludedIds: Set<String>,
    owner: MetadataAccessOwner,
    allowed: () -> Boolean,
    capture: (String, String) -> AddonPersonMetaLease?,
    load: suspend (AddonManifest, AddonCatalog, String, () -> Boolean) -> String?,
): AddonRelatedResult? = withTimeoutOrNull(SIMILAR_TIMEOUT_MS) {
    fun permitted() = owner.isCurrent() && allowed()
    if (!permitted()) return@withTimeoutOrNull null
    val selection = firstEligibleSimilarLease(type, exactTitleIds, ::permitted, capture) ?: return@withTimeoutOrNull null
    val exactTitleId = selection.titleId
    val lease = selection.lease
    val catalog = selection.catalog
    fun current() = permitted() && lease.isCurrent()
    if (!current()) return@withTimeoutOrNull null
    val payload = try {
        load(lease.manifest, catalog, exactTitleId, ::current)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } ?: return@withTimeoutOrNull null
    if (!current() || payload.length > SIMILAR_MAX_BYTES || payload.endsWith("\n...[truncated]")) return@withTimeoutOrNull null
    val result = try {
        withContext(Dispatchers.Default) {
            if (!current()) null else parseAddonSimilarCatalog(payload, type, excludedIds + exactTitleId, lease.manifest)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } ?: return@withTimeoutOrNull null
    if (!current()) return@withTimeoutOrNull null
    AddonRelatedResult(result, exactTitleId, ::current)
}
