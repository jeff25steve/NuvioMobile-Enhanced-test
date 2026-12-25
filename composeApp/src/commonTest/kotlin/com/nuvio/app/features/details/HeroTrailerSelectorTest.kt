package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
