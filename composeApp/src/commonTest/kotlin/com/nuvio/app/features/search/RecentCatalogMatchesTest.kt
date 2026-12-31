package com.nuvio.app.features.search

import com.nuvio.app.core.time.parseZonedIsoDateTimeToEpochMs
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.details.MetaExternalRating
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class RecentCatalogMatchesTest {
    private val allowedA = "https://example.test/a/manifest.json"
    private val allowedB = "https://example.test/b/manifest.json"
    private val removed = "https://example.test/removed/manifest.json"
    private val now = checkNotNull(parseZonedIsoDateTimeToEpochMs("2026-12-30T12:00:00Z"))

    private fun item(id: String, title: String, type: String = "movie") = MetaPreview(id, type, title)
    private fun section(url: String, vararg items: MetaPreview, type: String = "movie", key: String = url) =
        HomeCatalogSection(
            key = key, title = "Fixture", subtitle = "", addonName = "Fixture",
            target = CatalogTarget.Addon(url, type, "fixture"), items = items.toList(),
        )

    private fun source(vararg sections: HomeCatalogSection): List<RecentCatalogSection> {
        val collector = RecentCatalogCollector(sections.map { it.key }, setOf(allowedA, allowedB)) { true }
        for (section in sections) {
            val target = section.target as? CatalogTarget.Addon ?: continue
            collector.recordSuccess(section.key, target.manifestUrl, target.contentType, target.catalogId, section)
        }
        return collector.finish()
    }

    private fun matches(
        sections: List<RecentCatalogSection>,
        query: String = "amelie",
        hideUnreleased: Boolean = true,
        scanLimit: Int = 4000,
        resultLimit: Int = 12,
    ) = buildRecentCatalogMatches(sections, setOf(allowedA, allowedB), query,
        hideUnreleased, "2026-12-30", now, scanLimit, resultLimit)

    @Test
    fun exactOwnedOriginAndTypeAreRequiredBeforeAnyLocalMatch() {
        val server = section(allowedA, item("server", "Amélie")).copy(
            key = "server", target = CatalogTarget.Server("connection", "library", "movie"),
        )
        val fixture = source(
            section(allowedA, item("allowed", "Amélie"),
                item("stale-preferred", "Amélie").copy(preferredMetaProviderKey = voiceSearchProviderKey(removed)),
                item("type-mismatch", "Amélie", "series")),
            section(removed, item("removed", "Amélie")),
            server,
        )
        assertEquals(listOf("allowed"), matches(fixture).map { it.id })
        assertTrue(matches(fixture, query = "a").isEmpty())
        assertTrue(matches(fixture, query = "x".repeat(257)).isEmpty())
    }

    @Test
    fun normalizedTitleAndAliasRankWithoutChangingCanonicalTitleOrRoute() {
        val fixture = source(
            section(allowedA,
                item("contains", "My Amelie"),
                item("prefix", "Amelie Returns"),
                item("alias", "Original title").copy(
                    alternateTitles = listOf("Amélie"), preferredMetaProviderKey = voiceSearchProviderKey(allowedB),
                ),
                item("exact", "Amélie"),
            ),
        )
        val result = matches(fixture)
        assertEquals(listOf("exact", "alias", "prefix", "contains"), result.map { it.id })
        assertEquals("Amélie", result.first().name)
        val alias = result[1]
        assertEquals("Original title", alias.name)
        assertEquals(voiceSearchProviderKey(allowedA), alias.catalogMetaProviderKey)
        assertEquals(voiceSearchProviderKey(allowedB), alias.preferredMetaProviderKey)
        assertEquals(listOf("punctuation"), matches(source(section(allowedA,
            item("punctuation", "Spider-Man"))), query = "spider man").map { it.id })
    }

    @Test
    fun exactTypedRoutesDeduplicateLocallyAndRemainDistinctAcrossOrigins() {
        val duplicate = item("same", "Amélie")
        val fixture = source(
            section(allowedA, duplicate),
            section(allowedA, duplicate, key = "duplicate"),
            section(allowedB, duplicate),
            section(allowedA, duplicate.copy(type = "series"), type = "series", key = "series"),
        )
        val result = matches(fixture)
        assertEquals(3, result.size)
        assertEquals(listOf("movie", "movie", "series"), result.map { it.type })
        assertEquals(listOf(voiceSearchProviderKey(allowedA), voiceSearchProviderKey(allowedB),
            voiceSearchProviderKey(allowedA)), result.map { it.catalogMetaProviderKey })
        val remote = listOf(section(allowedA, duplicate))
        val remaining = filterRecentCatalogMatchesAlreadyRemote(result, remote)
        assertEquals(1, remaining.size)
        assertEquals(listOf("series"), remaining.map { it.type })
        assertEquals(listOf(voiceSearchProviderKey(allowedA)), remaining.map { it.catalogMetaProviderKey })
        assertEquals(listOf(duplicate), remote.single().items)
    }

    @Test
    fun compactSuggestionsOmitVisualDuplicatesWithoutConflatingOpaqueRoutes() {
        val first = item("opaque-a", "Amélie").copy(releaseInfo = "2001", catalogMetaProviderKey = "a")
        val duplicate = first.copy(id = "opaque-b", catalogMetaProviderKey = "b")
        val otherYear = duplicate.copy(releaseInfo = "2024")
        val otherTitle = duplicate.copy(name = "Amélie Returns")
        val imdb = item("tt0211915", "Amélie").copy(releaseInfo = "2002", catalogMetaProviderKey = "a")
        val imdbAlias = imdb.copy(name = "Different title alias", catalogMetaProviderKey = "b")
        val all = listOf(first, duplicate, otherYear, otherTitle, imdb, imdbAlias)
        assertEquals(listOf(first, otherYear, otherTitle, imdb), compactRecentCatalogSuggestions(all))
        assertEquals(6, all.size)
    }

    @Test
    fun roundRobinScanRetainsOtherOwnedCataloguesAndMinimizesCachedPayload() {
        val rated = item("other", "Amélie").copy(
            externalRatings = listOf(MetaExternalRating("IMDB", 8.0)),
            homeHeroAddonRatings = listOf(MetaExternalRating("TOMATOES", 90.0)),
            poster = "https://example.test/old-custom-poster", banner = "https://example.test/banner",
            detailArtworkUrl = "https://example.test/home-artwork", customPosterOverlayApplied = true,
            description = "Unneeded cached metadata", releaseInfo = "2024",
        )
        val fixture = source(
            section(allowedA, item("a1", "Amélie"), item("a2", "Amélie")),
            section(allowedB, rated),
        )
        val result = matches(fixture, scanLimit = 2)
        assertEquals(listOf("a1", "other"), result.map { it.id })
        assertTrue(result[1].externalRatings.isEmpty())
        assertTrue(result[1].homeHeroAddonRatings.isEmpty())
        assertNull(result[1].poster)
        assertNull(result[1].banner)
        assertNull(result[1].detailArtworkUrl)
        assertNull(result[1].description)
        assertTrue(!result[1].customPosterOverlayApplied)
        assertEquals("2024", result[1].releaseInfo)
    }

    @Test
    fun cachedSuggestionActionRequiresCurrentLeaseQuerySettingsAndExactItem() {
        val item = item("one", "Amélie")
        var current = true
        var opened = 0
        val result = RecentCatalogMatchResult("amelie", true, listOf(item)) { current }
        assertTrue(result.isCurrent(" amelie ", true))
        assertTrue(!result.openIfCurrent(item, "other", true) { opened++ })
        assertTrue(!result.openIfCurrent(item, "amelie", false) { opened++ })
        assertTrue(!result.openIfCurrent(item.copy(id = "forged"), "amelie", true) { opened++ })
        assertTrue(result.openIfCurrent(item, "amelie", true) { opened++ })
        current = false
        assertTrue(!result.isCurrent("amelie", true))
        assertTrue(!result.openIfCurrent(item, "amelie", true) { opened++ })
        assertEquals(1, opened)
    }

    @Test
    fun sessionReusesOnlyCurrentSourceAndRetiresPreviousQuery() = runTest {
        var current = true
        var captures = 0
        val input = RecentCatalogSearchInput(source(section(allowedA, item("one", "Amélie"))),
            setOf(allowedA)) { current }
        val session = RecentCatalogSearchSession(
            capture = { captures++; input },
            today = { "2026-12-30" }, now = { now },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val first = assertNotNull(session.find("amelie", true))
        val second = assertNotNull(session.find("amel", true))
        assertEquals(1, captures)
        assertTrue(!first.isCurrent("amelie", true))
        assertTrue(second.isCurrent("amel", true))
        current = false
        assertTrue(!second.isCurrent("amel", true))
        assertNull(session.find("amelie", true))
        assertEquals(2, captures)
    }

    @Test
    fun clearWhileSourceCaptureSuspendsRejectsOldCompletion() = runTest {
        val gate = CompletableDeferred<RecentCatalogSearchInput?>()
        val input = RecentCatalogSearchInput(source(section(allowedA, item("one", "Amélie"))),
            setOf(allowedA)) { true }
        val session = RecentCatalogSearchSession(
            capture = { gate.await() },
            today = { "2026-12-30" }, now = { now },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val pending = async { session.find("amelie", true) }
        runCurrent()
        session.clear()
        gate.complete(input)
        assertNull(pending.await())
    }

    @Test
    fun boundedProjectionHonorsCancellationDuringScan() {
        val fixture = listOf(RecentCatalogSection(allowedA, "movie", (1..128).map { item("id-$it", "Amélie") }))
        var checks = 0
        assertFailsWith<CancellationException> {
            buildRecentCatalogMatches(fixture, setOf(allowedA), "amelie",
                hideUnreleasedContent = true, todayIsoDate = "2026-12-30", nowEpochMs = now,
                checkCancelled = { if (++checks == 3) throw CancellationException("fixture") })
        }
        assertEquals(3, checks)
    }


    @Test
    fun onlySuccessesFromExactCurrentRequestAreCollectedAndRetirementDropsEverything() {
        var current = true
        val collector = RecentCatalogCollector(listOf("first", "failed", "second"), setOf(allowedA, allowedB)) { current }
        val fresh = section(allowedA, item("a", "Amélie"), key = "first")
        val second = section(allowedB, item("b", "Amélie"), key = "second")
        // A retained row from a failed request is never supplied; wrong key/target is rejected.
        collector.recordSuccess("second", allowedB, "movie", "wrong-catalog", second)
        collector.recordSuccess("missing", allowedA, "movie", "fixture", fresh)
        collector.recordSuccess("failed", allowedA, "movie", "fixture", second)
        assertTrue(collector.finish().isEmpty())
        collector.recordSuccess("second", allowedB, "movie", "fixture", second)
        collector.recordSuccess("first", allowedA, "movie", "fixture", fresh)
        assertEquals(listOf("a", "b"), collector.finish().flatMap { it.items }.map { it.id })
        current = false
        assertTrue(collector.finish().isEmpty())
    }

    @Test
    fun sourceStoreRejectsLatePublicationAndClearsRevokedSource() {
        val store = RecentCatalogSourceStore()
        val first = store.begin()
        var ownerCurrent = true
        val firstInput = RecentCatalogSearchInput(source(section(allowedA, item("old", "Amélie"))),
            setOf(allowedA)) { ownerCurrent && store.isCurrent(first) }
        assertTrue(store.publish(first, firstInput))
        assertEquals(firstInput, store.capture())
        val second = store.begin()
        assertTrue(!store.publish(first, firstInput))
        assertNull(store.capture())
        val secondInput = RecentCatalogSearchInput(source(section(allowedB, item("new", "Amélie"))),
            setOf(allowedB)) { ownerCurrent && store.isCurrent(second) }
        assertTrue(store.publish(second, secondInput))
        assertEquals(secondInput, store.capture())
        ownerCurrent = false
        assertNull(store.capture())
        ownerCurrent = true
        // A revoked input must not reappear even if a test lease toggles back.
        assertNull(store.capture())
        assertTrue(!store.publish(second, secondInput))
    }

    @Test
    fun sourceChangesWakeAnActiveQueryForPublicationAndRetirement() = runTest {
        val store = RecentCatalogSourceStore()
        var changes = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.changes.collect { changes++ }
        }
        assertEquals(1, changes)
        val token = store.begin()
        val input = RecentCatalogSearchInput(source(section(allowedA, item("new", "Amélie"))), setOf(allowedA)) {
            store.isCurrent(token)
        }
        assertTrue(store.publish(token, input))
        runCurrent()
        assertEquals(2, changes)
        store.begin()
        runCurrent()
        assertEquals(3, changes)
    }

    @Test
    fun collectorBoundsMemoryAndRejectsOversizedRouteFactsInsteadOfChangingThem() {
        val catalog = section(allowedA, item("unsafe", "Amélie").copy(preferredMetaProviderKey = "x".repeat(33)),
            *(1..30).map { item("id-$it", "Amélie") }.toTypedArray(), key = "one")
        val collector = RecentCatalogCollector(listOf("one"), setOf(allowedA)) { true }
        collector.recordSuccess("one", allowedA, "movie", "fixture", catalog)
        val rows = collector.finish().single().items
        assertEquals(17, rows.size)
        assertTrue(rows.none { it.id == "unsafe" })
    }

    @Test
    fun existingUnreleasedPreferenceAndBoundedSearchArePreserved() {
        val fixture = source(section(allowedA,
            item("future", "Amelie").copy(rawReleaseDate = "2027-01-01"),
            item("future-year", "Amelie").copy(releaseInfo = "2027"),
            item("now", "Amelie").copy(rawReleaseDate = "2026-12-30T11:00:00Z"),
            item("unknown", "Amelie"),
        ))
        assertEquals(listOf("now", "unknown"), matches(fixture).map { it.id })
        assertEquals(listOf("future", "future-year", "now", "unknown"),
            matches(fixture, hideUnreleased = false).map { it.id })
        assertEquals(listOf("future"), matches(fixture, hideUnreleased = false,
            scanLimit = 2, resultLimit = 1).map { it.id })
        assertTrue(matches(fixture, scanLimit = 0).isEmpty())
    }
}
