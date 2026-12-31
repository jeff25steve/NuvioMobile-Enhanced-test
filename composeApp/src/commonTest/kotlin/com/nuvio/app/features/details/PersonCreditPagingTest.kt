package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PersonCreditPagingTest {
    private val source = CreditSource(wikiId = "Q42")
    private val first = PublicCreditPageCursor("2020-01-01", "Q100")
    private val older = PublicCreditPageCursor("2010-01-01", "Q200")
    private val unknown = PublicCreditPageCursor("", "Q300")
    private fun page(cursor: PublicCreditPageCursor?, vararg cards: MetaPreview) =
        PublicCreditPage(PublicCredits(titles = cards.toList()), cursor)
    private fun film(id: String) = MetaPreview(id, "movie", "Film")
    private fun series(id: String) = MetaPreview(id, "series", "Series")

    @Test
    fun mixedFrontierCanAdvanceEachCategoryWithoutReplayingEarlierLoadedPages() {
        val initial = PersonCreditPaging.start(source, null, first, 300)!!
        val mixed = initial.requestFor(PersonFilmographyKind.All)!!
        assertNull(mixed.media)
        assertEquals(first, mixed.after)
        val movie = initial.requestFor(PersonFilmographyKind.Movies)!!
        val advanced = initial.advance(movie, page(older, film("tt1234567")))!!
        assertEquals(older, advanced.requestFor(PersonFilmographyKind.Movies)?.after)
        val all = advanced.requestFor(PersonFilmographyKind.All)!!
        assertEquals(PublicCreditMedia.SERIES, all.media)
        assertEquals(first, all.after)
        val aligned = advanced.advance(all, page(older, series("tt7654321")))!!
        assertNull(aligned.requestFor(PersonFilmographyKind.All)?.media)
        assertEquals(older, aligned.requestFor(PersonFilmographyKind.All)?.after)
        val unknownPage = aligned.advance(aligned.requestFor(PersonFilmographyKind.All)!!, page(unknown, series("tt7654322")))!!
        assertEquals(unknown, unknownPage.requestFor(PersonFilmographyKind.All)?.after)
    }

    @Test
    fun typedSupplementNeverRequestsTheAlreadyInstalledCategoryAndExhaustionIsFinal() {
        val initial = PersonCreditPaging.start(source, PublicCreditMedia.SERIES, first, 300)!!
        assertNull(initial.requestFor(PersonFilmographyKind.Movies))
        val request = initial.requestFor(PersonFilmographyKind.All)!!
        assertEquals(PublicCreditMedia.SERIES, request.media)
        val exhausted = initial.advance(request, page(null, series("tt7654321")))!!
        assertNull(exhausted.requestFor(PersonFilmographyKind.All))
        assertNull(exhausted.requestFor(PersonFilmographyKind.Series))
    }

    @Test
    fun oldOrNonAdvancingPageCannotMoveAFrontierAndBoundedCapacityIsExplicit() {
        val initial = PersonCreditPaging.start(source, null, first, 2_999)!!
        val request = initial.requestFor(PersonFilmographyKind.All)!!
        assertEquals(1, request.size)
        assertNull(initial.advance(request, page(first, film("tt1234567"))))
        val advanced = initial.advance(request, page(older, film("tt1234567")))!!
        assertTrue(advanced.reachedCapacity)
        val rollover = advanced.requestFor(PersonFilmographyKind.All)!!
        assertEquals(300, rollover.size)
        assertEquals(older, rollover.after)
        val nextWindow = advanced.advance(rollover, page(unknown, series("tt7654321")))!!
        assertTrue(nextWindow.isOlderWindow)
        assertFalse(nextWindow.reachedCapacity)
        assertEquals(first, nextWindow.resetToInitial().requestFor(PersonFilmographyKind.All)?.after)
        assertFalse(nextWindow.resetToInitial().isOlderWindow)
        assertNull(advanced.advance(request, page(unknown, series("tt7654321"))))
    }

    @Test
    fun appendKeepsFirstExactTypedRouteAndIndependentPublicOnly() {
        val original = film("imdb:tt1234567").copy(preferredMetaProviderKey = "admitted")
        val duplicate = film("tt1234567")
        val typedSameId = series("tt1234567")
        val older = film("tt7654321")
        val initial = PersonDetail(0, "Example", null, null, null, null, null, null, listOf(original), emptyList())
        val result = initial.appendPublicCreditPage(PublicCredits(titles = listOf(duplicate, typedSameId, older, older,
            film("tt7654322"), series("tt7654322"))))
        assertSame(original, result.movieCredits.first())
        assertEquals(listOf(original, older), result.movieCredits)
        assertTrue(result.tvCredits.isEmpty())
        assertFalse(result.movieCredits.first().preferredMetaProviderKey.isNullOrBlank())
    }

    @Test
    fun rollingWindowKeepsInitialInstalledAndPublicCardsAndResetIsExactWithoutRequest() {
        val installed = film("tmdb:123").copy(preferredMetaProviderKey = "installed")
        val initialShow = series("tt7654321")
        val intermediate = series("tt7654322")
        val next = series("tt7654323")
        val base = PersonDetail(99, "Installed person", null, null, null, null, null, null, listOf(installed), listOf(initialShow))
        val independent = base.copy(tmdbId = 0, movieCredits = emptyList())
        val initial = PersonCreditPageData(base, listOf(installed.stableKey()), true,
            independentPublic = independent,
            publicPaging = PersonCreditPaging.start(source, PublicCreditMedia.SERIES, first, 2_999)).seedPublicWindow()
        val firstRequest = initial.publicPaging!!.requestFor(PersonFilmographyKind.All)!!
        val accumulated = initial.appendPublicPage(firstRequest, page(older, intermediate))!!
        assertEquals(listOf(initialShow, intermediate), accumulated.person.tvCredits)
        val rollover = accumulated.publicPaging!!.requestFor(PersonFilmographyKind.All)!!
        val olderWindow = accumulated.appendPublicPage(rollover, page(unknown, next))!!
        assertTrue(olderWindow.publicPaging!!.isOlderWindow)
        assertSame(installed, olderWindow.person.movieCredits.single())
        assertEquals(listOf(initialShow, next), olderWindow.person.tvCredits)
        assertEquals(listOf(initialShow, next), olderWindow.independentPublic?.tvCredits)
        assertEquals(emptyList(), olderWindow.withoutRetiredAddon()?.person?.movieCredits)
        assertEquals(initial.person, olderWindow.resetPublicWindow()?.person)
        assertEquals(independent, olderWindow.withoutRetiredAddon()?.resetPublicWindow()?.person)
    }

    @Test
    fun actualStrictProviderSentinelFeedsPersonContinuationIncludingUnknownYear() {
        fun row(qid: String, code: String, type: String, date: String? = null) = buildJsonObject {
            fun binding(name: String, value: String) = put(name, buildJsonObject { put("value", value) })
            binding("subject", "http://www.wikidata.org/entity/Q42")
            binding("work", "http://www.wikidata.org/entity/$qid")
            binding("code", code)
            binding("type", type)
            binding("workLabel", "Verified $code")
            date?.let { binding("releaseKey", it) }
        }
        fun body(vararg rows: JsonObject) = buildJsonObject {
            put("results", buildJsonObject { put("bindings", JsonArray(rows.toList())) })
        }.toString()
        val initial = PersonCreditPaging.start(source, null, first, 2_999)!!
        val request = initial.requestFor(PersonFilmographyKind.All)!!
        val parsed = parsePublicCreditPage(body(row("Q200", "tt1234567", "movie", "2010-01-01"),
            row("Q300", "tt7654321", "series")), "Q42", request)!!
        assertEquals(listOf("tt1234567"), parsed.credits.titles.map { it.id })
        assertEquals(older, parsed.nextCursor)
        val following = initial.advance(request, parsed)!!
        val rollover = following.requestFor(PersonFilmographyKind.All)!!
        val unknownPage = parsePublicCreditPage(body(row("Q300", "tt7654321", "series")), "Q42", rollover)!!
        assertEquals(listOf("tt7654321"), unknownPage.credits.titles.map { it.id })
        assertNull(unknownPage.credits.titles.single().rawReleaseDate)
        assertNull(following.advance(rollover, unknownPage)!!.requestFor(PersonFilmographyKind.All))
    }

    @Test
    fun equalLookingReplacementReferencesAndSelectionReturnNeverReAdmitOldAction() {
        val first = film("tt1234567")
        val replacement = first.copy()
        assertEquals(first, replacement)
        assertFalse(PersonCreditReferenceKey(first) == PersonCreditReferenceKey(replacement))
        assertEquals(PersonCreditReferenceKey(first), PersonCreditReferenceKey(first))
        val epoch = PersonCreditActionEpoch()
        val old = epoch.capture()
        assertTrue(epoch.admits(old))
        epoch.retire()
        epoch.retire()
        assertFalse(epoch.admits(old))
        assertTrue(epoch.admits(epoch.capture()))
    }
}
