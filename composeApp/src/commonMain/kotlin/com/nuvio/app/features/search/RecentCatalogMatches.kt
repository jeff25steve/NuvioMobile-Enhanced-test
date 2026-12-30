package com.nuvio.app.features.search

import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.isUnreleased
import com.nuvio.app.features.voice.LocalTitleMatcher
import com.nuvio.app.features.voice.voiceSearchReleaseYear

internal const val RECENT_HOME_CATALOG_SECTION_LIMIT = 222
private const val MAX_RECENT_SECTION_ITEMS = 18
private const val MAX_RECENT_CATALOG_SCAN = 4_000
private const val MAX_RECENT_CATALOG_MATCHES = 12

private data class RecentCatalogRouteKey(
    val type: String,
    val id: String,
    val preferred: String?,
    val catalog: String?,
)

private fun MetaPreview.recentCatalogRouteKey() =
    RecentCatalogRouteKey(type, id, preferredMetaProviderKey, catalogMetaProviderKey)

private class RecentCatalogCursor(
    val providerKey: String,
    val contentType: String,
    val items: Iterator<MetaPreview>,
)

private data class RecentCatalogRank(val rank: Int, val item: MetaPreview)

/**
 * Projection over successful, owner-fenced current-session Home catalogue
 * admissions only; never reads storage, probes providers or implies offline playback.
 */
internal fun buildRecentCatalogMatches(
    sections: List<RecentCatalogSection>,
    ownedManifestUrls: Set<String>,
    query: String,
    hideUnreleasedContent: Boolean,
    todayIsoDate: String,
    nowEpochMs: Long,
    scanLimit: Int = MAX_RECENT_CATALOG_SCAN,
    resultLimit: Int = MAX_RECENT_CATALOG_MATCHES,
    checkCancelled: () -> Unit = {},
): List<MetaPreview> {
    if (query.length > 256 || ownedManifestUrls.isEmpty()) return emptyList()
    val normalized = LocalTitleMatcher.normalize(query)
    if (normalized.length < 2) return emptyList()
    val scanCap = scanLimit.coerceIn(0, MAX_RECENT_CATALOG_SCAN)
    val resultCap = resultLimit.coerceIn(0, MAX_RECENT_CATALOG_MATCHES)
    if (scanCap == 0 || resultCap == 0) return emptyList()

    // Provider keys are routing hints, not authority. Require exact URL
    // membership first, and reject any ambiguous key among owned URLs.
    val uniqueProviderKeys = ownedManifestUrls.asSequence()
        .filter(String::isNotBlank)
        .groupingBy(::voiceSearchProviderKey)
        .eachCount()
        .filterValues { it == 1 }
        .keys
    val cursors = ArrayDeque<RecentCatalogCursor>()
    for (section in sections.asSequence().take(RECENT_HOME_CATALOG_SECTION_LIMIT)) {
        checkCancelled()
        if (section.manifestUrl.isBlank() || section.manifestUrl !in ownedManifestUrls) continue
        val providerKey = voiceSearchProviderKey(section.manifestUrl)
        if (providerKey !in uniqueProviderKeys || section.contentType !in setOf("movie", "series")) continue
        if (section.items.isNotEmpty()) {
            cursors.addLast(RecentCatalogCursor(providerKey, section.contentType, section.items.iterator()))
        }
    }

    // Round-robin across bounded sections, and keep only the best few
    // matching routes. A single large catalogue cannot consume every slot.
    val best = mutableListOf<RecentCatalogRank>()
    var scanned = 0
    while (cursors.isNotEmpty() && scanned < scanCap) {
        if (scanned % 64 == 0) checkCancelled()
        val cursor = cursors.removeFirst()
        val item = cursor.items.next()
        if (cursor.items.hasNext()) cursors.addLast(cursor)
        scanned++
        if (item.type != cursor.contentType || item.id.isBlank() || item.name.isBlank() ||
            item.name.length > 512 || item.name.any(Char::isUnsafeRecentCatalogTitleCharacter)
        ) continue
        val preferred = item.preferredMetaProviderKey?.takeIf(String::isNotBlank)
        if (preferred != null && preferred !in uniqueProviderKeys) continue
        val rank = recentCatalogMatchRank(item, normalized) ?: continue
        if (hideUnreleasedContent && item.isUnreleased(todayIsoDate, nowEpochMs)) continue
        // Only the fields visible in the text suggestion and exact route pins
        // cross the Home→Search boundary. Never carry cached Home artwork URLs,
        // overlays, critic ratings or descriptions into a Search detail launch.
        val routed = MetaPreview(
            id = item.id,
            type = item.type,
            name = item.name,
            releaseInfo = item.releaseInfo,
            rawReleaseDate = item.rawReleaseDate,
            preferredMetaProviderKey = preferred,
            catalogMetaProviderKey = cursor.providerKey,
        )
        val key = routed.recentCatalogRouteKey()
        val existing = best.indexOfFirst { it.item.recentCatalogRouteKey() == key }
        if (existing >= 0) {
            if (best[existing].rank <= rank) continue
            best.removeAt(existing)
        }
        val insertion = best.indexOfFirst { it.rank > rank }.let { if (it < 0) best.size else it }
        if (insertion >= resultCap) continue
        best.add(insertion, RecentCatalogRank(rank, routed))
        if (best.size > resultCap) best.removeAt(best.lastIndex)
    }
    return best.map(RecentCatalogRank::item)
}

private fun recentCatalogMatchRank(item: MetaPreview, query: String): Int? {
    fun rank(text: String, alias: Boolean): Int? {
        val normalized = LocalTitleMatcher.normalize(text)
        val offset = if (alias) 1 else 0
        return when {
            normalized == query -> offset
            normalized.startsWith(query) -> 2 + offset
            normalized.contains(query) -> 4 + offset
            else -> null
        }
    }
    var best = rank(item.name, alias = false)
    for (alias in item.alternateTitles.asSequence().take(8)) {
        if (alias.length > 160 || alias.any(Char::isUnsafeRecentCatalogTitleCharacter)) continue
        val match = rank(alias, alias = true) ?: continue
        if (best == null || match < best) best = match
    }
    return best
}

private val canonicalRecentImdbId = Regex("^tt[0-9]{7,12}$")
private data class RecentCatalogVisualKey(val type: String, val title: String, val year: Int?)

private fun MetaPreview.visualKey() = RecentCatalogVisualKey(type, name.trim(), voiceSearchReleaseYear())
private fun MetaPreview.canonicalKey(): Pair<String, String>? =
    id.takeIf(canonicalRecentImdbId::matches)?.let { type to it }

/**
 * Keep the first ranked exact route. Visually identical opaque IDs are merely
 * omitted from this optional text list, never merged or treated as equivalent.
 */
internal fun compactRecentCatalogSuggestions(local: List<MetaPreview>): List<MetaPreview> {
    val visuals = hashSetOf<RecentCatalogVisualKey>()
    val canonical = hashSetOf<Pair<String, String>>()
    return local.filter { item ->
        val visual = item.visualKey()
        val known = item.canonicalKey()
        if (visual in visuals || (known != null && known in canonical)) false else {
            visuals.add(visual)
            known?.let(canonical::add)
            true
        }
    }
}

/** Remove duplicate local cards, never suppress or reorder provider results. */
internal fun filterRecentCatalogMatchesAlreadyRemote(
    local: List<MetaPreview>,
    remote: List<HomeCatalogSection>,
): List<MetaPreview> {
    if (local.isEmpty() || remote.isEmpty()) return local
    data class Admission(
        val item: MetaPreview,
        val visual: RecentCatalogVisualKey,
        val canonical: Pair<String, String>?,
        val route: RecentCatalogRouteKey,
    )
    val remaining = local.map { Admission(it, it.visualKey(), it.canonicalKey(), it.recentCatalogRouteKey()) }.toMutableList()
    for (section in remote) {
        val target = section.target as? CatalogTarget.Addon
        val provider = target?.manifestUrl?.let(::voiceSearchProviderKey)
        for (item in section.items) {
            val visual = item.visualKey()
            val known = item.canonicalKey()
            val route = provider?.let {
                RecentCatalogRouteKey(item.type, item.id, item.preferredMetaProviderKey?.takeIf(String::isNotBlank), it)
            }
            remaining.removeAll { candidate ->
                candidate.visual == visual ||
                    (known != null && candidate.canonical == known) ||
                    (route != null && candidate.route == route)
            }
            if (remaining.isEmpty()) return emptyList()
        }
    }
    return remaining.map(Admission::item)
}

private fun Char.isUnsafeRecentCatalogTitleCharacter(): Boolean =
    code <= 0x1f || code in 0x7f..0x9f || code == 0x061c ||
        code in 0x200e..0x200f || code in 0x202a..0x202e || code in 0x2066..0x2069


/** A minimal, ephemeral source row; raw provider URLs are never formatted/logged. */
internal class RecentCatalogSection(
    val manifestUrl: String,
    val contentType: String,
    val items: List<MetaPreview>,
) {
    override fun toString(): String = "RecentCatalogSection"
}

/**
 * One normal Home refresh contributes only successful current-owner records.
 * Previous/restored Home rows are intentionally never supplied to this collector.
 * At most 222 sections × 18 items (3,996 titles), in request order.
 */
internal class RecentCatalogCollector(
    requestKeys: List<String>,
    private val ownedManifestUrls: Set<String>,
    private val current: () -> Boolean,
) {
    private val keys = requestKeys.distinct().take(RECENT_HOME_CATALOG_SECTION_LIMIT)
    private val keySet = keys.toSet()
    private val successful = mutableMapOf<String, RecentCatalogSection>()

    fun recordSuccess(cacheKey: String, expectedManifestUrl: String, expectedType: String, expectedCatalogId: String, section: HomeCatalogSection) {
        if (cacheKey !in keySet || !current()) return
        val target = section.target as? CatalogTarget.Addon ?: return
        if (target.manifestUrl != expectedManifestUrl || target.contentType != expectedType ||
            target.catalogId != expectedCatalogId || target.manifestUrl !in ownedManifestUrls ||
            target.contentType !in setOf("movie", "series")
        ) return
        val items = section.items.asSequence().take(MAX_RECENT_SECTION_ITEMS).mapNotNull { item ->
            if (item.type != target.contentType || item.id.isBlank() || item.id.length > 512 ||
                item.id.any(Char::isUnsafeRecentCatalogTitleCharacter) ||
                item.name.isBlank() || item.name.length > 512 ||
                item.name.any(Char::isUnsafeRecentCatalogTitleCharacter) ||
                (item.releaseInfo?.length ?: 0) > 128 || (item.rawReleaseDate?.length ?: 0) > 128 ||
                (item.preferredMetaProviderKey?.length ?: 0) > 32
            ) return@mapNotNull null
            MetaPreview(
                id = item.id, type = item.type, name = item.name,
                releaseInfo = item.releaseInfo, rawReleaseDate = item.rawReleaseDate,
                alternateTitles = item.alternateTitles.asSequence().take(8)
                    .filter { it.length <= 160 && it.none(Char::isUnsafeRecentCatalogTitleCharacter) }.toList(),
                preferredMetaProviderKey = item.preferredMetaProviderKey,
            )
        }.toList()
        if (items.isNotEmpty()) successful[cacheKey] = RecentCatalogSection(target.manifestUrl, target.contentType, items)
    }

    fun finish(): List<RecentCatalogSection> =
        if (current()) keys.mapNotNull(successful::get) else emptyList()
}

/** A local match batch is ephemeral, and never authorizes an outdated query or source. */
internal class RecentCatalogMatchResult(
    private val query: String,
    private val hideUnreleasedContent: Boolean,
    val items: List<MetaPreview>,
    private val current: () -> Boolean,
) {
    fun isCurrent(query: String, hideUnreleasedContent: Boolean): Boolean =
        query.trim() == this.query && hideUnreleasedContent == this.hideUnreleasedContent && current()

    fun openIfCurrent(
        item: MetaPreview,
        query: String,
        hideUnreleasedContent: Boolean,
        open: (MetaPreview) -> Unit,
    ): Boolean {
        if (item !in items || !isCurrent(query, hideUnreleasedContent)) return false
        open(item)
        return true
    }

    override fun toString(): String = "RecentCatalogMatchResult"
}

/** One profile-scoped, current provider snapshot; never persisted or logged. */
internal class RecentCatalogSearchInput(
    val sections: List<RecentCatalogSection>,
    val ownedManifestUrls: Set<String>,
    private val current: () -> Boolean,
) {
    fun isCurrent(): Boolean = current()
    override fun toString(): String = "RecentCatalogSearchInput"
}
