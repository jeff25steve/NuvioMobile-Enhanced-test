package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey

private const val PERSON_PUBLIC_PAGE_SIZE = 300
internal const val PERSON_PUBLIC_CREDIT_CAPACITY = 3_000

/**
 * One independently advancing frontier per exact media type. Equal frontiers
 * can be fetched together; otherwise All advances the earlier type only.
 * No cursor is fabricated from local, installed-addon, or TVmaze credits.
 */
@ConsistentCopyVisibility
internal data class PersonCreditPaging private constructor(
    val source: CreditSource,
    private val movieAfter: PublicCreditPageCursor?,
    private val seriesAfter: PublicCreditPageCursor?,
    private val admittedPublicCount: Int,
    private val initialMovieAfter: PublicCreditPageCursor?,
    private val initialSeriesAfter: PublicCreditPageCursor?,
    private val initialPublicCount: Int,
    val windowGeneration: Long = 0L,
) {
    val isOlderWindow: Boolean get() = windowGeneration > 0L
    val reachedCapacity: Boolean get() = admittedPublicCount >= PERSON_PUBLIC_CREDIT_CAPACITY &&
        (movieAfter != null || seriesAfter != null)

    fun hasRemaining(kind: PersonFilmographyKind): Boolean = when (kind) {
        PersonFilmographyKind.All -> movieAfter != null || seriesAfter != null
        PersonFilmographyKind.Movies -> movieAfter != null
        PersonFilmographyKind.Series -> seriesAfter != null
    }

    fun requestFor(kind: PersonFilmographyKind): PublicCreditPageRequest? {
        val remaining = PERSON_PUBLIC_CREDIT_CAPACITY - admittedPublicCount
        val size = if (remaining <= 0) PERSON_PUBLIC_PAGE_SIZE else minOf(PERSON_PUBLIC_PAGE_SIZE, remaining)
        return when (kind) {
            PersonFilmographyKind.Movies -> movieAfter?.let { PublicCreditPageRequest(size, PublicCreditMedia.MOVIE, it) }
            PersonFilmographyKind.Series -> seriesAfter?.let { PublicCreditPageRequest(size, PublicCreditMedia.SERIES, it) }
            PersonFilmographyKind.All -> when {
                movieAfter == null -> seriesAfter?.let { PublicCreditPageRequest(size, PublicCreditMedia.SERIES, it) }
                seriesAfter == null -> PublicCreditPageRequest(size, PublicCreditMedia.MOVIE, movieAfter)
                movieAfter == seriesAfter -> PublicCreditPageRequest(size, null, movieAfter)
                movieAfter.precedes(seriesAfter) -> PublicCreditPageRequest(size, PublicCreditMedia.MOVIE, movieAfter)
                else -> PublicCreditPageRequest(size, PublicCreditMedia.SERIES, seriesAfter)
            }
        }
    }

    /** Only an exact current, strictly advancing response can retire a cursor. */
    fun advance(request: PublicCreditPageRequest, page: PublicCreditPage): PersonCreditPaging? {
        if (!request.isValid()) return null
        val after = request.after ?: return null
        val expected = when (request.media) {
            null -> requestFor(PersonFilmographyKind.All)
            PublicCreditMedia.MOVIE -> requestFor(PersonFilmographyKind.Movies)
            PublicCreditMedia.SERIES -> requestFor(PersonFilmographyKind.Series)
        }
        if (request != expected) return null
        val titles = page.credits.titles
        if (titles.size > request.size || titles.any { it.type != "movie" && it.type != "series" }) return null
        if (request.media != null && titles.any { it.type != request.media.type }) return null
        val next = page.nextCursor
        if (next != null && (!next.isValid() || !after.precedes(next))) return null
        return copy(
            movieAfter = if (request.media == PublicCreditMedia.SERIES) movieAfter else next,
            seriesAfter = if (request.media == PublicCreditMedia.MOVIE) seriesAfter else next,
            admittedPublicCount = if (reachedCapacity) titles.size else admittedPublicCount + titles.size,
            windowGeneration = if (reachedCapacity) windowGeneration + 1L else windowGeneration,
        )
    }

    fun resetToInitial(): PersonCreditPaging = copy(movieAfter = initialMovieAfter, seriesAfter = initialSeriesAfter,
        admittedPublicCount = initialPublicCount, windowGeneration = 0L)

    override fun toString(): String = "PersonCreditPaging"

    companion object {
        fun start(source: CreditSource, initialMedia: PublicCreditMedia?, next: PublicCreditPageCursor?, admitted: Int): PersonCreditPaging? {
            if (next == null || !next.isValid() || admitted < 0 ||
                source.wikiId?.matches(Regex("Q[1-9][0-9]{0,11}")) != true) return null
            val movie = if (initialMedia == PublicCreditMedia.SERIES) null else next
            val series = if (initialMedia == PublicCreditMedia.MOVIE) null else next
            val count = admitted.coerceAtMost(PERSON_PUBLIC_CREDIT_CAPACITY)
            return PersonCreditPaging(source, movie, series, count, movie, series, count)
        }
    }
}

/** Match the exact public keyset ORDER BY: newest known key first, QID asc,
 * with unknown release keys last. Never compare displayed/localized titles. */
private fun PublicCreditPageCursor.precedes(other: PublicCreditPageCursor): Boolean =
    publicCreditCursorOrder.compare(this, other) < 0

private fun MetaPreview.personCreditIdentity(): String =
    personCreditImdbId()?.let { "$type:$it" } ?: stableKey()

/** Keep the first exact typed route/card; append only admitted new public works. */
internal fun PersonDetail.appendPublicCreditPage(credits: PublicCredits): PersonDetail {
    val existing = movieCredits.asSequence() + tvCredits.asSequence()
    val seen = existing.mapTo(mutableSetOf(), MetaPreview::personCreditIdentity)
    val imdbTypes = existing.mapNotNull { item -> item.personCreditImdbId()?.let { it to item.type } }
        .groupBy({ it.first }, { it.second })
    val incomingTypes = credits.titles.mapNotNull { item -> item.personCreditImdbId()?.let { it to item.type } }
        .groupBy({ it.first }, { it.second })
    val movies = mutableListOf<MetaPreview>()
    val series = mutableListOf<MetaPreview>()
    for (item in credits.titles) {
        if (item.type != "movie" && item.type != "series") continue
        val code = item.personCreditImdbId()?.takeIf { it == item.id } ?: continue
        if (imdbTypes[code]?.any { it != item.type } == true || incomingTypes[code]?.any { it != item.type } == true) continue
        if (!seen.add(item.personCreditIdentity())) continue
        if (item.type == "movie") movies += item else series += item
    }
    if (movies.isEmpty() && series.isEmpty()) return this
    return copy(
        movieCredits = if (movies.isEmpty()) movieCredits else movieCredits + movies,
        tvCredits = if (series.isEmpty()) tvCredits else tvCredits + series,
    )
}

/** Retain only the initial admitted raw cards for a no-network reset. The
 * current older window can replace incremental pages without losing the
 * installed-addon, TVmaze, origin, or first-page works. */
internal data class PersonCreditInitialWindow(
    val person: PersonDetail,
    val independentPublic: PersonDetail?,
) {
    override fun toString(): String = "PersonCreditInitialWindow"
}

internal fun PersonCreditPageData.seedPublicWindow(): PersonCreditPageData =
    if (publicPaging == null || initialPublicWindow != null) this
    else copy(initialPublicWindow = PersonCreditInitialWindow(person, independentPublic))

internal fun PersonCreditPageData.appendPublicPage(
    request: PublicCreditPageRequest,
    page: PublicCreditPage,
): PersonCreditPageData? {
    val paging = publicPaging ?: return null
    val advanced = paging.advance(request, page) ?: return null
    val seeded = seedPublicWindow()
    val initial = seeded.initialPublicWindow ?: return null
    val base = if (paging.reachedCapacity) initial.person else person
    val independent = if (paging.reachedCapacity) initial.independentPublic else independentPublic
    return seeded.copy(person = base.appendPublicCreditPage(page.credits),
        independentPublic = independent?.appendPublicCreditPage(page.credits),
        publicPaging = advanced)
}

internal fun PersonCreditPageData.resetPublicWindow(): PersonCreditPageData? {
    val paging = publicPaging?.takeIf { it.isOlderWindow } ?: return null
    val initial = initialPublicWindow ?: return null
    return copy(person = initial.person, independentPublic = initial.independentPublic,
        publicPaging = paging.resetToInitial())
}

/** A retired installed source can leave only separately admitted public data,
 * including its own exact continuation and original public-only reset window. */
internal fun PersonCreditPageData.withoutRetiredAddon(): PersonCreditPageData? {
    val independent = independentPublic ?: return null
    val initial = initialPublicWindow?.independentPublic?.let { PersonCreditInitialWindow(it, null) }
    return PersonCreditPageData(independent, publicPaging = publicPaging, initialPublicWindow = initial)
}

/** Local Compose cache keys must distinguish equal-looking replacement cards. */
internal class PersonCreditReferenceKey(private val reference: Any?) {
    override fun equals(other: Any?): Boolean = other is PersonCreditReferenceKey && reference === other.reference
    override fun hashCode(): Int = 0
}

/** UI-thread local action generation. Retire synchronously, not only after
 * recomposition, so A→B→A selection cannot revive a queued older action. */
internal class PersonCreditActionEpoch {
    private var current = Any()
    fun capture(): Any = current
    fun retire() { current = Any() }
    fun admits(expected: Any): Boolean = current === expected
}
