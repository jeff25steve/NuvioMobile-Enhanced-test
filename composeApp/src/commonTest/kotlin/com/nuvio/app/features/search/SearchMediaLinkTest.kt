package com.nuvio.app.features.search

import com.nuvio.app.core.deeplink.buildMetaDeepLinkUrl
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.details.buildMetaDetailsManifestCandidates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SearchMediaLinkTest {
    @Test
    fun exactPublicTmdbMovieAndSeriesLinksProduceOnlyTypedCanonicalIds() {
        assertEquals(SearchMediaLink("movie", "tmdb:123"),
            parseSearchMediaLink("https://www.themoviedb.org/movie/123-dune"))
        assertEquals(SearchMediaLink("series", "tmdb:456"),
            parseSearchMediaLink(" https://themoviedb.org/tv/456/ "))
        assertEquals(SearchMediaLink("movie", "tmdb:123"),
            parseSearchMediaLink("https://WWW.THEMOVIEDB.ORG/movie/123-Amélie?language=fr-FR"))
        assertEquals(SearchMediaLink("movie", "tmdb:123"),
            parseSearchMediaLink("https://www.themoviedb.org/movie/123-Am%C3%A9lie"))
    }

    @Test
    fun exactExistingNuvioMediaShareBuilderRoundTripsWithoutArbitraryProviderIds() {
        assertEquals(SearchMediaLink("movie", "tt0133093"),
            parseSearchMediaLink(buildMetaDeepLinkUrl("movie", "tt0133093")))
        assertEquals(SearchMediaLink("series", "tmdb:123"),
            parseSearchMediaLink(buildMetaDeepLinkUrl("series", "tmdb:123")))
        assertEquals(SearchMediaLink("series", "tt0944947"),
            parseSearchMediaLink(buildMetaDeepLinkUrl("series", "imdb:tt0944947")))
        assertNull(parseSearchMediaLink(buildMetaDeepLinkUrl("movie", "server:connection:item")))
        assertNull(parseSearchMediaLink(buildMetaDeepLinkUrl("movie", "opaque-provider-id")))
    }

    @Test
    fun ordinaryTextAndUntypedOrMalformedLinksStayOnExistingSearchPath() {
        listOf(
            "Dune 2021",
            "tt0133093",
            "https://www.imdb.com/title/tt0133093/",
            "see https://www.themoviedb.org/movie/123",
            "https://www.themoviedb.org/movie/123 cast",
            "https://www.themoviedb.org/person/123",
            "https://www.themoviedb.org/movie/123/credits",
            "https://www.themoviedb.org/movie/0",
            "https://www.themoviedb.org/movie/2147483648",
            "https://www.themoviedb.org/movie/00123",
            "https://www.themoviedb.org/movie/123-",
            "https://www.themoviedb.org/movie/123-foo%2Fcredits",
            "https://www.themoviedb.org/movie/123-foo%5Cbar",
            "https://www.themoviedb.org/movie/123-%00",
            "https://www.themoviedb.org/movie/123-%FF",
            "https://www.themoviedb.org/movie/123-%ZZ",
            "https://www.themoviedb.org/movie/123-%ＦＦ",
            "https://www.themoviedb.org/movie/123-%０Ａ",
            "https://www.themoviedb.org/movie/123-%C3",
            "https://www.themovıedb.org/movie/123",
            "nuvıo://meta?type=movie&id=tt0133093",
            "https://www.themoviedb.org/movie/123?language=",
            "https://www.themoviedb.org/movie/123#credits",
            "http://www.themoviedb.org/movie/123",
            "https://www.themoviedb.org.evil.test/movie/123",
            "https://evil.test/www.themoviedb.org/movie/123",
            "https://user:pass@www.themoviedb.org/movie/123",
            "https://www.themoviedb.org:443/movie/123",
            "https://www.themoviedb.org/movie/123?token=private",
            "https://www.themoviedb.org/movie/123?language=en-US&token=private",
            "nuvio://meta?type=movie&id=tmdb%3A123&token=private",
            "nuvio://meta?type=movie&type=series&id=tt0133093",
            "nuvio://meta?type=movie&id=tt0000000",
            "nuvio://meta?type=movie&id=tt0133093:1:2",
            "nuvio://meta?type=series&id=tmdb%3A0",
            "nuvio://meta?type=person&id=tmdb%3A123",
            "nuvio://meta?type=movie&id=tt0133093#fragment",
            "nuvio://auth?token=private",
            "nuvio://downloads",
            "nuvio://party/ABCD",
            "stremio://addon.example/manifest.json",
            "https://nuvio.tv/party/ABCD",
            "https://www.themoviedb.org/movie/123-" + "x".repeat(513),
        ).forEach { input -> assertNull(parseSearchMediaLink(input), input.take(80)) }
    }

    @Test
    fun exactTypedIdUsesExistingAuthorizedNativeAddonRoutingWithoutTmdbKey() {
        val link = parseSearchMediaLink("https://www.themoviedb.org/tv/123")!!
        val native = AddonManifest(
            id = "native", name = "Native", description = "", version = "1.0",
            resources = listOf(AddonResource("meta", listOf("series"), listOf("tmdb:"))),
            types = listOf("series"), transportUrl = "https://example.test/manifest.json",
        )
        val imdbOnly = native.copy(id = "imdb", resources = listOf(AddonResource("meta", listOf("series"), listOf("tt"))))
        val wrongType = native.copy(id = "movie", resources = listOf(AddonResource("meta", listOf("movie"), listOf("tmdb:"))))
        // With no TMDB credential/resolved mapping, MetaDetails passes original ID unchanged.
        val matches = buildMetaDetailsManifestCandidates(
            listOf(imdbOnly, wrongType, native), link.type, link.id, link.id, preferredProviderKey = null,
        )
        assertEquals(listOf(native), matches.map { it.manifest })
        assertEquals(listOf("tmdb:123"), matches.map { it.requestedId })
    }

    @Test
    fun onlyARecognizedOpenableLinkSuppressesProviderQuery() {
        val link = "https://www.themoviedb.org/movie/123-dune"
        val recognized = planSearchInput(" $link ", canOpen = true)
        assertEquals(SearchMediaLink("movie", "tmdb:123"), recognized.mediaLink)
        assertNull(recognized.providerQuery)
        assertEquals(false, recognized.isBlank)

        val unavailable = planSearchInput(" $link ", canOpen = false)
        assertNull(unavailable.mediaLink)
        assertNull(unavailable.providerQuery)
        assertEquals(SearchMediaLinkBlock.OpenUnavailable, unavailable.linkBlock)

        val unrecognized = "https://www.themoviedb.org/person/123"
        assertNull(planSearchInput(unrecognized, canOpen = true).mediaLink)
        assertNull(planSearchInput(unrecognized, canOpen = true).providerQuery)
        assertEquals(SearchMediaLinkBlock.Unsupported, planSearchInput(unrecognized, canOpen = true).linkBlock)
        assertEquals("Dune 2021", planSearchInput(" Dune 2021 ", canOpen = true).providerQuery)
        assertEquals(true, planSearchInput(" ", canOpen = true).isBlank)
        assertNull(planSearchInput(" ", canOpen = true).providerQuery)
    }

    @Test
    fun rejectedUriLikePastesNeverBecomeProviderOrHistoryQueries() {
        val rejected = listOf(
            "https://www.themoviedb.org/movie/123?token=private",
            "https://user:pass@www.themoviedb.org/movie/123",
            "nuvio://auth?token=private",
            "nuvio://party/ABCD",
            "stremio://addon.example/manifest.json",
            "https:/invalid.test/?token=private",
            "https: //invalid.test/?token=private",
            "https ://invalid.test/?token=private",
            "https%3A%2F%2Finvalid.test%2F%3Ftoken%3Dprivate",
            "https%3A//invalid.test/?token=private",
            "https:%2F%2Finvalid.test/?token=private",
            "junk %3A%2F%2Finvalid.test/?token=private",
            "weird-prefix:" + "x".repeat(90) + "://invalid.test/?token=private",
            "h\u0000ttps://invalid.test/?token=private",
            "https\u200b://invalid.test/?token=private",
            "www\u200b.example.test/path",
            "see https://example.test/?token=private",
            "//example.test/path?token=private",
            "www.example.test/path",
            "mailto:person@example.test",
            "magnet:?xt=private",
            "data:text/plain,private",
            "tel:+123456789",
            "file:/private/file",
            "addon.example/manifest.json?token=private",
            "addon.example?token=private",
            "addon.example#private",
            "addon.example%2Fmanifest.json%3Ftoken%3Dprivate",
            "user:pass@addon.example/path",
            "user:pass@myserver/path",
            "192.168.1.5:8080/path?token=private",
            "[2001:db8::1]/private",
            "localhost:8080/path",
            "intent://some/action",
        )
        for (input in rejected) for (canOpen in listOf(true, false)) {
            val plan = planSearchInput(input, canOpen)
            assertNull(plan.providerQuery)
            assertNull(plan.mediaLink)
            assertEquals(SearchMediaLinkBlock.Unsupported, plan.linkBlock)
            assertEquals(false, plan.isBlank)
        }
        for (title in listOf("Mission: Impossible", "Star Trek: Discovery", "Dune 2021", "WWW", "The Matrix", "The%20Title", "Mr. Robot", "Dr.Who?", "Title / Other?", "example.com", "A.B/C", "Title:Part")) {
            val plan = planSearchInput(title, canOpen = true)
            assertEquals(title, plan.providerQuery)
            assertNull(plan.linkBlock)
        }
    }

    @Test
    fun uriLikePastesAreNeverAddedToOrDisplayedFromSearchHistory() {
        val ordinary = listOf("Mission: Impossible", "Star Trek: Discovery")
        val links = listOf(
            "https://www.themoviedb.org/movie/123",
            "nuvio://auth?token=fixture-private",
            "https://user:fixture-private@example.test/path",
        )
        assertEquals(ordinary, normalizeSearchHistoryEntries(links + ordinary, 10))
        for (link in links) {
            assertEquals(ordinary, applySearchHistoryEntry(ordinary, link, 10))
        }
        assertEquals(listOf("Dune 2021") + ordinary, applySearchHistoryEntry(ordinary, " Dune 2021 ", 10))
    }

    @Test
    fun savedStateKeepsOrdinaryTitleTextButNeverPastedUriMaterial() {
        assertEquals(" Mission: Impossible ", saveableSearchText(" Mission: Impossible "))
        assertEquals(" ", saveableSearchText(" "))
        assertEquals("", saveableSearchText("https://www.themoviedb.org/movie/123-dune"))
        assertEquals("", saveableSearchText("nuvio://auth?token=fixture-private"))
        assertEquals("", saveableSearchText("https%3A%2F%2Fexample.test%2Fprivate"))
        assertEquals("", saveableSearchText("https://user:fixture-private@example.test"))
        assertEquals("", saveableSearchText("addon.example/manifest.json?token=fixture-private"))
    }

    @Test
    fun explicitlyEncodedKnownSchemesNeverBecomeOrdinaryQueries() {
        val rejected = listOf(
            "file%3A%2Fprivate%2Ffixture",
            "content%3a%2fprivate%2fmedia",
            "mailto%3Afixture%40example.test",
            "nuvio%3Aauth%3Ftoken%3Dfixture-private",
            "stremio%3Ainstall%3Fkey%3Dfixture",
            "magnet%3A%3Fxt%3Dfixture",
            "data%3Atext%2Fplain%2Cfixture",
            "tel%3A%2B123456789",
            "intent%3Aprivate",
            "javascript%3Avoid%280%29",
        )
        val ordinary = listOf("Mission: Impossible", "Star Trek: Discovery", "Title%3APart",
            "File: The Movie", "File%3A The Movie", "Data: The Movie")
        for (input in rejected) {
            for (canOpen in listOf(true, false)) {
                val plan = planSearchInput(input, canOpen)
                assertNull(plan.providerQuery)
                assertNull(plan.mediaLink)
                assertEquals(SearchMediaLinkBlock.Unsupported, plan.linkBlock)
            }
            assertEquals("", saveableSearchText(input))
            assertEquals(ordinary, applySearchHistoryEntry(ordinary, input, 10))
        }
        for (title in ordinary) assertEquals(title, planSearchInput(title, true).providerQuery)
    }

    @Test
    fun explicitActionStillRequiresExactCurrentInputAndAvailableCallback() {
        val first = parseSearchMediaLink("https://www.themoviedb.org/movie/123")!!
        assertEquals(first, searchMediaLinkForInput("https://www.themoviedb.org/movie/123", canOpen = true))
        assertNull(searchMediaLinkForInput("https://www.themoviedb.org/movie/123", canOpen = false))
        assertNull(first.openPreviewIfCurrent("https://www.themoviedb.org/tv/123", "Open movie"))
        assertNull(first.openPreviewIfCurrent("https://www.themoviedb.org/movie/123", "Open movie") { false })
        val preview = first.openPreviewIfCurrent("https://www.themoviedb.org/movie/123", "Open movie")!!
        assertEquals("movie", preview.type)
        assertEquals("tmdb:123", preview.id)
        assertEquals("Open movie", preview.name)
        assertNull(preview.poster)
        assertNull(preview.preferredMetaProviderKey)
        assertNull(preview.catalogMetaProviderKey)
    }
}
