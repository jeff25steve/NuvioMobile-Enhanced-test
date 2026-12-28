package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest

class HeroTrailerSelectorTest {

    @Test
    fun `selects official non-season YouTube trailer first`() {
        val trailers = listOf(
            trailer(id = "teaser", type = "Teaser", official = true, publishedAt = "2026-02-01"),
            trailer(id = "season", type = "Trailer", official = true, seasonNumber = 2, publishedAt = "2026-03-01"),
            trailer(id = "official", type = "Trailer", official = true, publishedAt = "2026-01-01"),
        )

        assertEquals("official", selectHeroTrailer(trailers)?.id)
    }

    @Test
    fun `falls back to addon-style YouTube trailer when official flag is absent`() {
        val trailers = listOf(
            trailer(id = "clip", type = "Clip", official = false, publishedAt = "2026-02-01"),
            trailer(id = "addon", type = "Trailer", official = false, publishedAt = "2026-01-01"),
        )

        assertEquals("addon", selectHeroTrailer(trailers)?.id)
    }

    @Test
    fun `uses season trailer when only season trailers are available`() {
        val trailers = listOf(
            trailer(id = "season-one", type = "Trailer", official = false, seasonNumber = 1),
            trailer(id = "season-two", type = "Trailer", official = true, seasonNumber = 2),
        )

        assertEquals("season-two", selectHeroTrailer(trailers)?.id)
    }

    @Test
    fun `filters out non YouTube trailers`() {
        val trailers = listOf(
            trailer(id = "vimeo", site = "Vimeo", type = "Trailer", official = true),
            trailer(id = "youtube", site = "YouTube", type = "Teaser", official = false),
        )

        assertEquals("youtube", selectHeroTrailer(trailers)?.id)
    }

    @Test
    fun `returns null for empty or unsupported trailer lists`() {
        assertNull(selectHeroTrailer(emptyList()))
        assertNull(selectHeroTrailer(listOf(trailer(id = "blank", key = ""))))
        assertNull(selectHeroTrailer(listOf(trailer(id = "other", site = "Vimeo"))))
    }

    @Test
    fun `selects a direct URL trailer when no TMDB trailer is available`() {
        val trailers = listOf(
            trailer(id = "addon-youtube", type = "Trailer", official = false),
            trailer(id = "direct", site = "Direct", url = "https://cdn.example.com/trailer.mp4"),
        )

        assertEquals("direct", selectHeroTrailer(trailers)?.id)
    }

    @Test
    fun `prefers a TMDB trailer over a direct URL trailer`() {
        val trailers = listOf(
            trailer(id = "direct", site = "Direct", url = "https://cdn.example.com/trailer.mp4"),
            trailer(id = "tmdb", type = "Teaser", fromTmdb = true),
        )
        assertEquals("tmdb", selectHeroTrailer(trailers)?.id)
    }

    @Test
    fun `better duplicate metadata is not masked by the first row`() {
        val seasonVersion = trailer(id = "season", key = "same-video", seasonNumber = 2)
        val officialVersion = trailer(id = "official", key = "same-video", official = true)
        val unrelatedTeaser = trailer(id = "other", type = "Teaser", official = true)
        assertEquals("official", selectHeroTrailer(listOf(seasonVersion, unrelatedTeaser, officialVersion))?.id)
        assertEquals("official", selectHeroTrailer(listOf(officialVersion, unrelatedTeaser, seasonVersion))?.id)
    }

    @Test
    fun `duplicate video retains authoritative provider priority`() {
        val addon = trailer(id = "addon", key = "same-video")
        val verified = trailer(id = "tmdb", key = "same-video", fromTmdb = true, official = true)
        val direct = trailer(id = "direct", site = "Direct", url = "https://cdn.example.com/trailer.mp4")
        assertEquals("tmdb", selectHeroTrailer(listOf(addon, direct, verified))?.id)
    }

    @Test
    fun `identical ranked duplicate retains first row`() {
        val first = trailer(id = "first", key = "same-video").copy(name = "Trailer")
        val second = first.copy(id = "second")
        assertEquals("first", selectHeroTrailer(listOf(first, second))?.id)
    }

    @Test
    fun `restricted build ranks playable direct trailers without selecting YouTube`() {
        val youtube = trailer(id = "tmdb", fromTmdb = true, official = true)
        val direct = trailer(id = "direct", site = "Direct", url = "https://cdn.example.com/trailer.mp4")
        assertEquals(direct, selectHeroTrailer(listOf(youtube, direct), youTubePlaybackEnabled = false))
        assertNull(selectHeroTrailer(listOf(youtube), youTubePlaybackEnabled = false))
        assertEquals(youtube, selectHeroTrailer(listOf(youtube, direct), youTubePlaybackEnabled = true))
    }

    @Test
    fun `direct playback works independently of YouTube policy and resolver`() = runTest {
        val direct = trailer(id = "direct", site = "Direct", url = "https://cdn.example.com/trailer.mp4")
        for (enabled in listOf(false, true)) {
            assertEquals(
                TrailerPlaybackSource(videoUrl = direct.url!!),
                resolveHeroTrailerPlayback(direct, enabled) { error("Direct trailers must bypass YouTube resolution") },
            )
        }
    }

    @Test
    fun `restricted or invalid trailers cannot reach the YouTube resolver`() = runTest {
        val youtube = trailer(id = "youtube")
        val invalid = youtube.copy(url = "not-a-media-url")
        assertNull(selectHeroTrailer(listOf(invalid)))
        var invoked = false
        val resolver: suspend (String) -> TrailerPlaybackSource? = { invoked = true; null }
        assertNull(resolveHeroTrailerPlayback(youtube, false, resolver))
        assertNull(resolveHeroTrailerPlayback(invalid, true, resolver))
        assertTrue(!invoked)
    }

    @Test
    fun `enabled YouTube playback preserves resolver result and cancellation`() = runTest {
        val youtube = trailer(id = "youtube", key = "test-video")
        val result = TrailerPlaybackSource("https://media.example/video.mp4", "https://media.example/audio.m4a")
        assertEquals(result, resolveHeroTrailerPlayback(youtube, true) { url ->
            assertEquals("https://www.youtube.com/watch?v=test-video", url)
            result
        })
        assertNull(resolveHeroTrailerPlayback(youtube, true) { error("provider unavailable") })
        assertFailsWith<CancellationException> {
            resolveHeroTrailerPlayback(youtube, true) { throw CancellationException("cancelled") }
        }
    }

    @Test
    fun `Home keeps preferred resolved YouTube source and only calls its resolver once`() = runTest {
        val youtube = trailer(id = "tmdb", fromTmdb = true, official = true)
        val direct = trailer(id = "direct", site = "Direct", url = "https://example.invalid/direct.mp4")
        val expected = TrailerPlaybackSource("https://example.invalid/video.mp4", "https://example.invalid/audio.m4a")
        var calls = 0
        assertEquals(expected, resolveHomeHeroTrailerPlayback(listOf(direct, youtube), true) { url ->
            calls++
            assertEquals("https://www.youtube.com/watch?v=tmdb", url)
            expected
        })
        assertEquals(1, calls)
    }

    @Test
    fun `Home uses highest ranked valid direct fallback after unavailable preferred YouTube`() = runTest {
        val youtube = trailer(id = "tmdb", fromTmdb = true, official = true)
        val directTeaser = trailer(id = "teaser", type = "Teaser", site = "Direct", url = "https://example.invalid/teaser.mp4")
        val directOfficial = trailer(id = "official", official = true, site = "Direct", url = "https://example.invalid/official.mp4")
        val invalid = trailer(id = "invalid", fromTmdb = true, site = "Direct", url = "not-a-media-url")
        for (throwFailure in listOf(false, true)) {
            var calls = 0
            assertEquals(
                TrailerPlaybackSource(videoUrl = directOfficial.url!!),
                resolveHomeHeroTrailerPlayback(listOf(directTeaser, invalid, youtube, directOfficial), true) {
                    calls++
                    if (throwFailure) error("provider unavailable")
                    null
                },
            )
            assertEquals(1, calls)
        }
    }

    @Test
    fun `Home does not retry other YouTube rows and respects restricted playback policy`() = runTest {
        val youtube = trailer(id = "tmdb", fromTmdb = true, official = true)
        val other = trailer(id = "other", official = true)
        val direct = trailer(id = "direct", site = "Direct", url = "https://example.invalid/direct.mp4")
        var calls = 0
        assertNull(resolveHomeHeroTrailerPlayback(listOf(other, youtube), true) { calls++; null })
        assertEquals(1, calls)
        assertNull(resolveHomeHeroTrailerPlayback(listOf(other, youtube), false) { calls++; null })
        assertEquals(
            TrailerPlaybackSource(videoUrl = direct.url!!),
            resolveHomeHeroTrailerPlayback(listOf(youtube, direct), false) { calls++; null },
        )
        assertEquals(1, calls)
    }

    @Test
    fun `Home resolution cancellation never falls back to another trailer`() = runTest {
        val youtube = trailer(id = "tmdb", fromTmdb = true, official = true)
        val direct = trailer(id = "direct", site = "Direct", url = "https://example.invalid/direct.mp4")
        var calls = 0
        assertFailsWith<CancellationException> {
            resolveHomeHeroTrailerPlayback(listOf(youtube, direct), true) {
                calls++
                throw CancellationException("cancelled")
            }
        }
        assertEquals(1, calls)
    }

    private fun trailer(
        id: String,
        key: String = id,
        site: String = "YouTube",
        type: String = "Trailer",
        official: Boolean = false,
        publishedAt: String? = null,
        seasonNumber: Int? = null,
        url: String? = null,
        fromTmdb: Boolean = false,
    ): MetaTrailer =
        MetaTrailer(
            id = id,
            key = key,
            name = id,
            site = site,
            type = type,
            official = official,
            publishedAt = publishedAt,
            seasonNumber = seasonNumber,
            url = url,
            fromTmdb = fromTmdb,
        )
}
