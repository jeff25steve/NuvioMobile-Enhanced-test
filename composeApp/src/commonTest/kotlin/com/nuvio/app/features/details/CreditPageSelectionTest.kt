package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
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
            listOf(MetaPreview("tt1234567", "movie", "Film")), emptyList())
        val ordered = PersonCreditPageData(addon, listOf("movie:tt1234567"))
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
            loadPublic = { public },
            ownerIsCurrent = { true },
        )
        assertEquals(PersonCreditPageData(public.copy(name = "Name", biography = "Bio"), requiresAddonPermission = true), result)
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
            loadPublic = { public },
            ownerIsCurrent = { true },
            addonIsAllowed = { allowed },
        ))
        allowed = true
        assertEquals(PersonCreditPageData(public), resolvePublicPersonCreditPage(
            loadAddon = { PersonCreditPageData(addon.copy(movieCredits = emptyList()), emptyList()) },
            loadPublic = { allowed = false; public },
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
            PersonCreditPageData(public.copy(name = "Name", profilePhoto = "addon photo"), requiresAddonPermission = true),
            resolvePublicPersonCreditPage(
                loadAddon = { PersonCreditPageData(addon, emptyList()) },
                loadPublic = { public },
                ownerIsCurrent = { true },
            ),
        )
    }
}
