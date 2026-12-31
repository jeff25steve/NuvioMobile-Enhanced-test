package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityHeader
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbEntityRailType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CreditPageSelectionTest {
    private data class Page(val header: String, val titles: List<String>)

    @Test
    fun preferredTitlesWinWithoutPublicRequest() = runTest {
        val preferred = Page("preferred", listOf("film"))
        assertEquals(preferred, resolveCreditPage(
            preferProvider = true,
            loadPreferred = { preferred },
            loadPublic = { error("must not request public credits") },
            hasTitles = { it.titles.isNotEmpty() },
        ))
    }

    @Test
    fun keylessRouteSkipsPreferredRequest() = runTest {
        val public = Page("public", listOf("show"))
        assertEquals(public, resolveCreditPage(
            preferProvider = false,
            loadPreferred = { error("must not request without credential") },
            loadPublic = { public },
            hasTitles = { it.titles.isNotEmpty() },
        ))
    }

    @Test
    fun failedPreferredRouteUsesAvailablePublicCredits() = runTest {
        val public = Page("public", listOf("show"))
        assertEquals(public, resolveCreditPage(
            preferProvider = true,
            loadPreferred = { null },
            loadPublic = { public },
            hasTitles = { it.titles.isNotEmpty() },
        ))
    }

    @Test
    fun metadataOnlyPreferredPageCanRetainHeaderAndRecoverMissingTitles() = runTest {
        val preferred = Page("rich header", emptyList())
        val public = Page("source", listOf("film", "show"))
        assertEquals(public.copy(header = preferred.header), resolveCreditPage(
            preferProvider = true,
            loadPreferred = { preferred },
            loadPublic = { public },
            hasTitles = { it.titles.isNotEmpty() },
            mergePreferredHeader = { fallback, primary -> fallback.copy(header = primary.header) },
        ))
    }

    @Test
    fun emptyPublicResultDoesNotDiscardAvailablePreferredMetadata() = runTest {
        val preferred = Page("rich header", emptyList())
        for (fallback in listOf(null, Page("empty", emptyList()))) {
            assertEquals(preferred, resolveCreditPage(
                preferProvider = true,
                loadPreferred = { preferred },
                loadPublic = { fallback },
                hasTitles = { it.titles.isNotEmpty() },
            ))
        }
    }

    @Test
    fun cancelledPreferredRequestNeverStartsFallback() = runTest {
        var usedPublic = false
        assertFailsWith<CancellationException> {
            resolveCreditPage<Page>(
                preferProvider = true,
                loadPreferred = { throw CancellationException("screen left") },
                loadPublic = { usedPublic = true; null },
                hasTitles = { it.titles.isNotEmpty() },
            )
        }
        assertFalse(usedPublic)
    }

    @Test
    fun preferredPersonHeaderKeepsPublicFilmographyAndAttribution() {
        val show = MetaPreview("tt1234567", "series", "Show")
        val public = PersonDetail(0, "Public name", null, "1980-01-01", null, null, null, "Actor",
            emptyList(), listOf(show), mazePersonId = 123)
        val preferred = PersonDetail(99, "Canonical name", "Biography", null, null, "Place", "photo", " ",
            emptyList(), emptyList())
        assertEquals(public.copy(name = "Canonical name", biography = "Biography", placeOfBirth = "Place", profilePhoto = "photo"),
            mergePreferredPersonCreditHeader(public, preferred))
    }

    @Test
    fun preferredEntityHeaderKeepsPublicIdAndNonPaginatedRail() {
        val rail = TmdbEntityRail(TmdbEntityMediaType.TV, TmdbEntityRailType.RECENT,
            listOf(MetaPreview("tt1234567", "series", "Show")))
        val public = TmdbEntityBrowseData(TmdbEntityHeader(0, TmdbEntityKind.NETWORK, "Public", null,
            "IE", null, null), listOf(rail))
        val preferred = TmdbEntityBrowseData(TmdbEntityHeader(99, TmdbEntityKind.NETWORK, "Canonical", "logo",
            null, "Label", "Description"), emptyList())
        assertEquals(public.copy(header = public.header.copy(name = "Canonical", logo = "logo", secondaryLabel = "Label", description = "Description")),
            mergePreferredEntityCreditHeader(public, preferred))
    }

    @Test
    fun revokedOwnerNeverStartsFallbackOrPublishesLateResult() = runTest {
        var current = true
        var publicStarts = 0
        assertNull(resolveCreditPage<Page>(
            preferProvider = true,
            loadPreferred = { current = false; null },
            loadPublic = { publicStarts++; Page("late", listOf("show")) },
            hasTitles = { it.titles.isNotEmpty() },
            ownerIsCurrent = { current },
        ))
        assertEquals(0, publicStarts)
        current = true
        assertNull(resolveCreditPage<Page>(
            preferProvider = false,
            loadPreferred = { error("not requested") },
            loadPublic = { publicStarts++; current = false; Page("late", listOf("show")) },
            hasTitles = { it.titles.isNotEmpty() },
            ownerIsCurrent = { current },
        ))
        assertEquals(1, publicStarts)
    }

    @Test
    fun absentSourcesRemainAbsent() = runTest {
        assertNull(resolveCreditPage<Page>(
            preferProvider = true,
            loadPreferred = { null },
            loadPublic = { null },
            hasTitles = { it.titles.isNotEmpty() },
        ))
    }

    @Test
    fun completeInstalledAddonFilmographyWinsWithoutPublicRequest() = runTest {
        val addon = PersonDetail(99, "Name", "Bio", null, null, null, null, null,
            listOf(MetaPreview("tt1234567", "movie", "Film")), listOf(MetaPreview("tt7654321", "series", "Show")))
        val ordered = PersonCreditPageData(addon, listOf("movie:tt1234567", "series:tt7654321"))
        val result = resolvePublicPersonCreditPage(
            loadAddon = { ordered },
            loadPublic = { error("must not request public credits") },
            ownerIsCurrent = { true },
        )
        assertEquals(ordered.copy(requiresAddonPermission = true), result)
    }

    @Test
    fun headerOnlyAddonPreservesVerifiedPublicIdentityAndAttribution() = runTest {
        val addon = PersonDetail(99, "Name", "Bio", null, null, null, null, null, emptyList(), emptyList())
        val public = PersonDetail(0, "Public", null, "1980-01-01", null, null, null, null,
            emptyList(), listOf(MetaPreview("tt1234567", "series", "Show")), mazePersonId = 123)
        val result = resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, emptyList()) },
            loadPublic = { PersonCreditPageData(public) },
            ownerIsCurrent = { true },
        )
        assertEquals(PersonCreditPageData(public.copy(name = "Name", biography = "Bio"), requiresAddonPermission = true, independentPublic = public), result)
    }

    @Test
    fun revokedAddonOwnerNeverStartsPublicRequestOrReturnsCredits() = runTest {
        val addon = PersonDetail(99, "Name", "Bio", null, null, null, null, null,
            listOf(MetaPreview("tt1234567", "movie", "Film")), emptyList())
        var current = true
        assertNull(resolvePublicPersonCreditPage(
            loadAddon = { current = false; PersonCreditPageData(addon, emptyList()) },
            loadPublic = { error("revoked owner must not request") },
            ownerIsCurrent = { current },
        ))
    }

    @Test
    fun addonHeaderSurvivesUnavailablePublicResultWithoutInventedTitles() = runTest {
        val addon = PersonDetail(99, "Name", "Bio", null, null, null, null, null, emptyList(), emptyList())
        assertEquals(PersonCreditPageData(addon, emptyList(), requiresAddonPermission = true), resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, emptyList()) },
            loadPublic = { null },
            ownerIsCurrent = { true },
        ))
        assertNull(resolvePublicPersonCreditPage(
            loadAddon = { null },
            loadPublic = { null },
            ownerIsCurrent = { true },
        ))
    }

    @Test
    fun mixedProviderOrderUsesTypedIdentityAndRetainsProjectedCards() {
        val movie = MetaPreview("tmdb:123", "movie", "Film", popularity = 99.0)
        val show = MetaPreview("tmdb:123", "series", "Show", popularity = 1.0)
        val extra = MetaPreview("tt1234567", "movie", "Other")
        val ordered = orderPersonCreditPage(
            listOf(movie, show, extra),
            listOf("series:tmdb:123", "movie:tmdb:123", "series:tmdb:123", "series:missing"),
        )
        assertEquals(listOf(show, movie, extra), ordered)
        assertEquals(listOf(movie, show, extra), orderPersonCreditPage(listOf(show, movie, extra), null))
    }

    @Test
    fun revokedAddonPermissionDiscardsAddonTitlesAndHeaderBeforeFallbackAdoption() = runTest {
        val addon = PersonDetail(99, "Name", "Bio", null, null, null, null, null,
            listOf(MetaPreview("tt1234567", "movie", "Film")), emptyList())
        val public = PersonDetail(0, "Public", null, null, null, null, null, null,
            emptyList(), listOf(MetaPreview("tt1234567", "series", "Show")), mazePersonId = 123)
        var allowed = true
        assertEquals(PersonCreditPageData(public), resolvePublicPersonCreditPage(
            loadAddon = { allowed = false; PersonCreditPageData(addon, listOf("movie:tt1234567")) },
            loadPublic = { PersonCreditPageData(public) },
            ownerIsCurrent = { true },
            addonIsAllowed = { allowed },
        ))
        allowed = true
        assertEquals(PersonCreditPageData(public), resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon.copy(movieCredits = emptyList()), emptyList()) },
            loadPublic = { allowed = false; PersonCreditPageData(public) },
            ownerIsCurrent = { true },
            addonIsAllowed = { allowed },
        ))
    }

    @Test
    fun disabledAddonPermissionNeverStartsAddonRequest() = runTest {
        assertNull(resolvePublicPersonCreditPage(
            loadAddon = { error("must not request without permission") },
            loadPublic = { null },
            ownerIsCurrent = { true },
            addonIsAllowed = { false },
        ))
    }

    @Test
    fun twoHeaderOnlySourcesPreserveUsefulPublicFactsWithoutInventingFilmography() = runTest {
        val addon = PersonDetail(99, "Name", null, null, null, null, "addon photo", null, emptyList(), emptyList())
        val public = PersonDetail(0, "Public", "Biography", "1980-01-01", null, "Place", null, "Actor",
            emptyList(), emptyList())
        assertEquals(
            PersonCreditPageData(public.copy(name = "Name", profilePhoto = "addon photo"), requiresAddonPermission = true, independentPublic = public),
            resolvePublicPersonCreditPage(
                loadAddon = { PersonCreditPageData(addon, emptyList()) },
                loadPublic = { PersonCreditPageData(public) },
                ownerIsCurrent = { true },
            ),
        )
    }

    @Test
    fun movieOnlyAddonDoesNotSuppressMissingSeriesAndPreservesExactAddonRoute() = runTest {
        val movie = MetaPreview("imdb:tt1234567", "movie", "Installed film", preferredMetaProviderKey = "admitted")
        val show = MetaPreview("tt7654321", "series", "Verified show")
        val donor = MetaPreview("tt1234567", "movie", "Public duplicate")
        val addon = PersonDetail(99, "Installed person", "Bio", null, null, null, null, null, listOf(movie), emptyList())
        val public = PersonDetail(0, "Public person", null, null, null, null, null, null, listOf(donor), listOf(show, show), mazePersonId = 123)
        var requests = 0
        val result = resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, listOf(movie.stableKey())) },
            loadPublic = { missing -> assertEquals(PublicCreditMedia.SERIES, missing); requests++; PersonCreditPageData(public) },
            ownerIsCurrent = { true },
        )
        assertEquals(1, requests)
        assertEquals(PersonCreditPageData(addon.copy(tvCredits = listOf(show), mazePersonId = 123), listOf(movie.stableKey()), true, independentPublic = public.copy(movieCredits = emptyList(), tvCredits = listOf(show))), result)
        assertEquals(listOf(movie, show), orderPersonCreditPage(listOf(show, movie), result?.providerOrderedKeys))
    }

    @Test
    fun seriesOnlyAddonDoesNotSuppressVerifiedMoviesAndDoesNotBorrowSeriesAttribution() = runTest {
        val film = MetaPreview("tt1234567", "movie", "Verified film")
        val show = MetaPreview("tmdb:123", "series", "Installed show", preferredMetaProviderKey = "admitted")
        val addon = PersonDetail(99, "Installed person", null, null, null, null, null, null, emptyList(), listOf(show))
        val public = PersonDetail(0, "Public person", null, null, null, null, null, null, listOf(film), listOf(MetaPreview("tt7654321", "series", "Other")), mazePersonId = 123)
        val result = resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, listOf(show.stableKey())) },
            loadPublic = { missing -> assertEquals(PublicCreditMedia.MOVIE, missing); PersonCreditPageData(public) },
            ownerIsCurrent = { true },
        )
        assertEquals(PersonCreditPageData(addon.copy(movieCredits = listOf(film)), listOf(show.stableKey()), true, independentPublic = public.copy(tvCredits = emptyList(), mazePersonId = null)), result)
    }

    @Test
    fun missingBucketUnavailableKeepsInstalledPartialAndRetiredOwnerCannotAdoptIt() = runTest {
        val film = MetaPreview("tt1234567", "movie", "Installed film")
        val show = MetaPreview("tt7654321", "series", "Later series")
        val addon = PersonDetail(99, "Installed person", null, null, null, null, null, null, listOf(film), emptyList())
        val page = PersonCreditPageData(addon, listOf(film.stableKey()))
        assertEquals(page.copy(requiresAddonPermission = true), resolvePublicPersonCreditPage(
            loadAddon = { page }, loadPublic = { null }, ownerIsCurrent = { true },
        ))
        var current = true
        assertNull(resolvePublicPersonCreditPage(
            loadAddon = { page },
            loadPublic = { current = false; PersonCreditPageData(addon.copy(movieCredits = emptyList(), tvCredits = listOf(show))) },
            ownerIsCurrent = { current },
        ))
    }

    @Test
    fun exactPublicBridgeRejectsMissingConflictingAndInvalidIdentitiesWithoutLosingOrigin() = runTest {
        val origin = CreditSource(wikiId = "Q42", mazeId = 123, titleId = "tt1234567", titleType = "movie", titleName = "Original")
        var requests = 0
        assertEquals(origin, resolveMissingPersonCreditSource(origin, 99) { stripped, id ->
            requests++
            assertEquals(99, id)
            assertEquals(origin.copy(wikiId = null, mazeId = null), stripped)
            stripped.copy(wikiId = "Q42", mazeId = 123, titleId = "untrusted")
        })
        assertEquals(1, requests)
        for ((wiki, maze) in listOf(null to 123, "Q43" to 123, "Q42" to null, "Q42" to 124, "bad" to 123)) {
            assertNull(resolveMissingPersonCreditSource(origin, 99) { stripped, _ -> stripped.copy(wikiId = wiki, mazeId = maze) })
        }
        assertNull(resolveMissingPersonCreditSource(origin, 0) { _, _ -> error("no positive exact ID") })
        val noIds = origin.copy(wikiId = null, mazeId = null)
        assertEquals(noIds.copy(wikiId = "Q42"), resolveMissingPersonCreditSource(noIds, 99) { stripped, _ -> stripped.copy(wikiId = "Q42") })
    }

    @Test
    fun supplementPermissionRetirementCannotAdoptMixedPage() = runTest {
        val film = MetaPreview("tt1234567", "movie", "Installed film")
        val show = MetaPreview("tt7654321", "series", "Verified show")
        val addon = PersonDetail(99, "Name", null, null, null, null, null, null, listOf(film), emptyList())
        var allowed = true
        assertNull(resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, listOf(film.stableKey())) },
            loadPublic = { missing ->
                assertEquals(PublicCreditMedia.SERIES, missing)
                allowed = false
                PersonCreditPageData(addon.copy(movieCredits = emptyList(), tvCredits = listOf(show)))
            },
            ownerIsCurrent = { true },
            addonIsAllowed = { allowed },
        ))
    }

    @Test
    fun admittedPartialPublishesBeforeSlowSupplementAndRetiredSourceLeavesIndependentBucket() = runTest {
        val movie = MetaPreview("imdb:tt1234567", "movie", "Installed film")
        val show = MetaPreview("tt7654321", "series", "Verified show")
        val addon = PersonDetail(99, "Installed person", null, null, null, null, null, null, listOf(movie), emptyList())
        val public = PersonDetail(0, "Public person", null, null, null, null, null, null, emptyList(), listOf(show))
        var sourceCurrent = true
        val partials = mutableListOf<PersonCreditPageData>()
        val page = PersonCreditPageData(addon, listOf(movie.stableKey()), sourceIsCurrent = { sourceCurrent })
        val result = resolvePublicPersonCreditPage(
            loadAddon = { page },
            loadPublic = { missing ->
                assertEquals(PublicCreditMedia.SERIES, missing)
                assertEquals(listOf(page.copy(requiresAddonPermission = true)), partials)
                kotlinx.coroutines.delay(1000)
                sourceCurrent = false
                PersonCreditPageData(public)
            },
            ownerIsCurrent = { true },
            onPartial = { partials += it },
        )
        assertEquals(PersonCreditPageData(public), result)
        assertFalse(partials.single().sourceIsCurrent())
    }

    @Test
    fun ownerRevocationDuringPartialPublicationPreventsSupplement() = runTest {
        var current = true
        val movie = MetaPreview("tt1234567", "movie", "Installed film")
        val addon = PersonDetail(99, "Name", null, null, null, null, null, null, listOf(movie), emptyList())
        assertNull(resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, listOf(movie.stableKey())) },
            loadPublic = { error("retired route cannot start public request") },
            ownerIsCurrent = { current },
            onPartial = { current = false },
        ))
    }

    @Test
    fun globalImdbConflictCannotSupplyOtherTypeWhileExactAliasesKeepFirstRoute() = runTest {
        val installed = MetaPreview("imdb:tt1234567", "movie", "Installed film")
        val conflicting = MetaPreview("tt1234567", "series", "Contradictory public work")
        val valid = MetaPreview("tt7654321", "series", "Verified show")
        val alias = valid.copy(id = "imdb:tt7654321")
        val addon = PersonDetail(99, "Name", null, null, null, null, null, null, listOf(installed), emptyList())
        val public = PersonDetail(0, "Name", null, null, null, null, null, null, emptyList(), listOf(conflicting, valid, alias))
        val result = resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon, listOf(installed.stableKey())) },
            loadPublic = { PersonCreditPageData(public) },
            ownerIsCurrent = { true },
        )!!
        assertEquals(listOf(installed), result.person.movieCredits)
        assertEquals(listOf(valid), result.person.tvCredits)
        assertEquals(listOf(conflicting, valid), result.independentPublic?.tvCredits)
        assertEquals(listOf(conflicting, valid), result.withoutRetiredAddon()?.person?.tvCredits)
    }
}
