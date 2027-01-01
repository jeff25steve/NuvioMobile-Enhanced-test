package com.nuvio.app.features.trakt

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val TRAKT_LIBRARY_PAGE_LIMIT = 1_000
private const val MAX_LIBRARY_PAGES = 10_000
private const val MAX_LIBRARY_ROWS = 1_000_000

/** Generation identifies the operation; token installation may replace the account inside it. */
internal class TraktLibraryReadStamp(
    val generation: Long,
    private val accountRevision: Any,
    val cacheBinding: String?,
) {
    override fun equals(other: Any?): Boolean = other is TraktLibraryReadStamp &&
        generation == other.generation && accountRevision === other.accountRevision && cacheBinding == other.cacheBinding
    override fun hashCode(): Int = generation.hashCode()
    override fun toString(): String = "TraktLibraryReadStamp"
}

/** All accesses use the existing Trakt auth-operation lock; bearer refresh is not account replacement. */
internal class TraktLibraryReadAccountRevision {
    private var revision = Any()
    fun stamp(generation: Long, cacheBinding: String? = null): TraktLibraryReadStamp =
        TraktLibraryReadStamp(generation, revision, cacheBinding)
    fun replaceAuthorization() { revision = Any() }
}

/** The durable opaque authorization binding closes cross-file crash windows. Legacy connected accounts
 * and their untagged cache still match; a missing/unreadable authorization never admits a cache. */
internal fun cachedTraktLibraryProjectionMatches(payloadBinding: String?, auth: TraktLibraryReadStamp?): Boolean =
    auth != null && auth.cacheBinding == payloadBinding

internal fun traktLibraryTabsMayBeReused(
    nonempty: Boolean,
    observed: TraktLibraryReadStamp?,
    current: TraktLibraryReadStamp,
): Boolean = nonempty && observed == current

/** Captured credential capability; never log or persist the headers. */
internal class TraktLibraryReadAuthority(
    val headers: Map<String, String>,
    val stamp: TraktLibraryReadStamp,
    private val fence: ((() -> Unit) -> Boolean),
) {
    fun isCurrent(): Boolean = fence {}
    fun runIfCurrent(action: () -> Unit): Boolean = fence(action)
    override fun toString(): String = "TraktLibraryReadAuthority"
}

internal class TraktLibraryPagingException : IllegalStateException("Incomplete Trakt library pagination")

internal data class TraktLibraryPage<T>(
    val items: List<T>,
    val headers: Map<String, String>,
)

internal fun traktLibraryMediaPath(listId: String?): String =
    if (listId == null) "/users/me/watchlist/movie,show/rank"
    else "/users/me/lists/$listId/items/movie,show"

/**
 * The provider may clamp the requested limit. Only its explicit pagination
 * headers establish completion; never stop on a short, nonterminal page.
 * A two-page window bounds transport concurrency to the old two typed lanes.
 */
internal suspend fun <T> fetchTraktLibraryMediaPages(
    isCurrent: () -> Boolean,
    typeOf: (T) -> String?,
    fetchPage: suspend (Int) -> TraktLibraryPage<T>,
): List<T> = coroutineScope {
    suspend fun checkCurrent() {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) throw CancellationException("Trakt library request retired")
    }
    suspend fun read(page: Int): Pair<TraktLibraryPage<T>, LibraryPagination> {
        checkCurrent()
        val response = fetchPage(page)
        checkCurrent()
        return response to LibraryPagination.parse(response.headers, page, response.items.size)
    }

    val (first, pagination) = read(1)
    val movies = ArrayList<T>()
    val shows = ArrayList<T>()
    var totalRows = 0

    fun append(response: TraktLibraryPage<T>) {
        if (response.items.size > MAX_LIBRARY_ROWS - totalRows) failPagination()
        totalRows += response.items.size
        for (row in response.items) {
            when (typeOf(row)?.lowercase()) {
                "movie" -> movies.add(row)
                "show" -> shows.add(row)
                else -> Unit
            }
        }
    }

    append(first)
    var next = 2
    while (next <= pagination.pageCount) {
        val page = next
        // At most two in flight, append by page number (not completion order).
        val pair = coroutineScope {
            val a = async { read(page) }
            val b = if (page < pagination.pageCount) async { read(page + 1) } else null
            listOfNotNull(a.await(), b?.await())
        }
        checkCurrent()
        for ((response, metadata) in pair) {
            if (metadata != pagination) failPagination()
            append(response)
        }
        next += pair.size
    }

    if (pagination.itemCount != null && totalRows != pagination.itemCount) failPagination()
    checkCurrent()
    // Preserve the prior movie-list then show-list stable tie order before
    // callers map and sort by listed_at / rank.
    movies.addAll(shows)
    movies
}

private data class LibraryPagination(
    val pageCount: Int,
    val effectiveLimit: Int?,
    val itemCount: Int?,
) {
    companion object {
        fun parse(headers: Map<String, String>, page: Int, rowCount: Int): LibraryPagination {
            val actualPage = headers.strictInt("x-pagination-page")
            val pageCount = headers.strictInt("x-pagination-page-count") ?: failPagination()
            val limit = headers.strictInt("x-pagination-limit")
            val items = headers.strictInt("x-pagination-item-count")
            if (actualPage != null && actualPage != page) failPagination()
            if (pageCount !in 0..MAX_LIBRARY_PAGES ||
                (limit != null && limit !in 1..TRAKT_LIBRARY_PAGE_LIMIT) ||
                (items != null && items !in 0..MAX_LIBRARY_ROWS) ||
                rowCount > (limit ?: TRAKT_LIBRARY_PAGE_LIMIT)
            ) failPagination()
            if (pageCount == 0) {
                if (page != 1 || rowCount != 0 || (items != null && items != 0)) failPagination()
            } else {
                if (page > pageCount || (rowCount == 0 && (pageCount > 1 || (items ?: 0) != 0))) failPagination()
            }
            return LibraryPagination(pageCount, limit, items)
        }
    }
}

private fun Map<String, String>.strictInt(name: String): Int? {
    val values = entries.filter { it.key.equals(name, ignoreCase = true) }
        .flatMap { it.value.split(',') }
        .map { value -> value.trim().takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
            ?.toIntOrNull() ?: failPagination() }
    if (values.isEmpty()) return null
    if (values.any { it != values.first() }) failPagination()
    return values.first()
}

private fun failPagination(): Nothing = throw TraktLibraryPagingException()
