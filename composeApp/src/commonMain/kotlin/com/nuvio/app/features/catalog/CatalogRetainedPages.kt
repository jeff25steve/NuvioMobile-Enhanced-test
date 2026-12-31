package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview
import kotlinx.atomicfu.atomic

/** An in-memory launch permit closed by Nav3's exact route disposal. */
class CatalogRouteLifetime internal constructor() {
    private val open = atomic(true)
    internal fun isOpen(): Boolean = open.value
    internal fun retire() { open.value = false }
}

/**
 * One exact installed add-on snapshot and manifest row. The fence enters the
 * existing auth/profile/add-on ownership gates before running a small local commit.
 */
internal class CatalogRetentionLease(
    private val sourceSnapshot: Any,
    private val sourceRow: Any,
    private val fence: (() -> Unit) -> Boolean,
) {
    fun sameSource(other: CatalogRetentionLease): Boolean =
        sourceSnapshot === other.sourceSnapshot && sourceRow === other.sourceRow

    fun <T> readIfCurrent(action: () -> T): T? {
        var result: T? = null
        return if (fence { result = action() }) result else null
    }

    override fun toString(): String = "CatalogRetentionLease"
}

/** The immutable visible snapshot plus its exclusively admitted pagination index. */
internal class RetainedCatalogPage(
    val owner: CatalogStateOwner,
    val lease: CatalogRetentionLease,
    val posterPattern: String,
    val state: CatalogUiState,
    val projection: CatalogPageProjection,
    val scroll: CatalogScrollPosition,
)

/**
 * The repository serializes access under its admission lock. Only route-backed,
 * accepted paged add-on snapshots are retained. The upper bounds cover rows and
 * conservative text/object accounting (not a measured heap-byte estimate).
 */
internal class CatalogRetainedPages(
    private val maxSessions: Int = 2,
    private val maxRows: Int = 2_000,
    private val maxBudgetBytes: Long = 4L * 1024 * 1024,
) {
    private data class Entry(val page: RetainedCatalogPage, val budget: Long)
    private val entries = linkedMapOf<CatalogStateOwner, Entry>()
    private var rows = 0
    private var bytes = 0L

    fun retain(page: RetainedCatalogPage): Boolean {
        remove(page.owner)
        val items = page.state.items
        if (page.owner.launchId == null || page.state.owner != page.owner ||
            page.state.isLoading || items !is CatalogProjectedItems ||
            items.isEmpty() || items.size > maxRows || maxSessions <= 0 ||
            (page.scroll.firstVisibleItemIndex !in items.indices || page.scroll.firstVisibleItemScrollOffset < 0)
        ) return false
        val overhead = 256L + page.posterPattern.length.toLong() * 2L +
            (page.state.errorMessage?.length?.toLong() ?: 0L) * 2L
        if (overhead > maxBudgetBytes) return false
        val budget = overhead + (items.catalogRetentionBudget(maxBudgetBytes - overhead) ?: return false)
        while (entries.isNotEmpty() &&
            (entries.size >= maxSessions || rows > maxRows - items.size || bytes > maxBudgetBytes - budget)
        ) {
            remove(entries.keys.first())
        }
        if (rows > maxRows - items.size || bytes > maxBudgetBytes - budget) return false
        entries[page.owner] = Entry(page, budget)
        rows += items.size
        bytes += budget
        return true
    }

    /** Caller holds the exact incoming lease fence. Consume once; mismatch discards. */
    fun take(owner: CatalogStateOwner, lease: CatalogRetentionLease, pattern: String): RetainedCatalogPage? {
        val page = remove(owner)?.page ?: return null
        return page.takeIf { it.lease.sameSource(lease) && it.posterPattern == pattern }
    }

    fun leases(): List<Pair<CatalogStateOwner, CatalogRetentionLease>> =
        entries.map { (owner, entry) -> owner to entry.page.lease }

    fun discardIfLease(owner: CatalogStateOwner, lease: CatalogRetentionLease) {
        if (entries[owner]?.page?.lease === lease) remove(owner)
    }

    fun retireLaunch(launchId: Long) {
        entries.keys.filter { it.launchId == launchId }.forEach(::remove)
    }

    fun clear() {
        entries.clear()
        rows = 0
        bytes = 0
    }

    private fun remove(owner: CatalogStateOwner): Entry? {
        val removed = entries.remove(owner) ?: return null
        rows -= removed.page.state.items.size
        bytes -= removed.budget
        return removed
    }
}

/** Count every retained preview text field and list member, including generated keys. */
private fun List<MetaPreview>.catalogRetentionBudget(limit: Long): Long? {
    var total = 0L
    fun add(amount: Long): Boolean {
        if (amount < 0L || amount > limit - total) return false
        total += amount
        return true
    }
    fun text(value: String?): Boolean = add(if (value == null) 0L else 40L + value.length.toLong() * 2L)
    for (item in this) {
        if (!add(512L) ||
            !text(item.id) || !text(item.type) || !text(item.name) ||
            !text(item.poster) || !text(item.banner) || !text(item.logo) ||
            !text(item.description) || !text(item.releaseInfo) || !text(item.rawReleaseDate) ||
            !text(item.imdbRating) || !text(item.rawPosterUrl) || !text(item.landscapePoster) ||
            !text(item.rawLandscapePosterUrl) || !text(item.runtime) || !text(item.status) ||
            !text(item.ageRating) || !text(item.language) || !text(item.preferredMetaProviderKey) ||
            !text(item.catalogMetaProviderKey) || !text(item.detailArtworkUrl) ||
            !add(40L + (item.type.length.toLong() + 1L + item.id.length) * 2L)
        ) return null
        for (strings in listOf(item.genres, item.alternateTitles, item.detailArtworkFallbackUrls)) {
            if (!add(32L + strings.size.toLong() * 8L)) return null
            for (value in strings) if (!text(value)) return null
        }
        for (ratings in listOf(item.externalRatings, item.homeHeroAddonRatings)) {
            if (!add(32L + ratings.size.toLong() * 40L)) return null
            for (rating in ratings) if (!text(rating.source)) return null
        }
    }
    return total
}
