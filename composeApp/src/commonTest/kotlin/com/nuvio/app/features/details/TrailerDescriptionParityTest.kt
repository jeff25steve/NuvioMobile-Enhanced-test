package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TrailerDescriptionParityTest {
    @Test
    fun providerDescriptionsSurviveLegacyMatchingStreamsAndDirectUrls() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "tt1234567", "type": "movie", "name": "Fixture",
                "trailers": [
                  {"source":"aaaaaaaaaaa","type":"Trailer","name":"Own title","description":"  Own description  "},
                  {"source":"bbbbbbbbbbb","type":"Trailer"},
                  {"source":"ccccccccccc","type":"Trailer","name":"Same title","description":" Same title "},
                  {"url":"https://example.invalid/legacy.mp4","title":"Legacy direct","description":"Legacy extras"},
                  {"url":"file:///data/local.mp4","title":"Invalid local","description":"Do not show"}
                ],
                "trailerStreams": [
                  {"ytId":"aaaaaaaaaaa","title":"Ignored stream title","description":"Ignored stream description"},
                  {"ytId":"bbbbbbbbbbb","title":"First stream title"},
                  {"ytId":"bbbbbbbbbbb","title":"Second stream title","description":"First available description"},
                  {"ytId":"bbbbbbbbbbb","description":"Later description"},
                  {"ytId":"ddddddddddd","title":"New stream trailer","description":"Useful details"},
                  {"ytId":"eeeeeeeeeee","description":"Description used as title"},
                  {"url":"https://example.invalid/stream.m3u8","title":"Direct stream","description":"Direct extras","thumbnail":"content://bad"},
                  {"url":"https://www.youtube.com/watch?v=abc","title":"Invalid page","description":"Do not show"}
                ]
              }
            }
            """.trimIndent(),
        )
        val byKey = result.trailers.associateBy { it.key }
        assertEquals(7, result.trailers.size)
        assertEquals("Own title", byKey.getValue("aaaaaaaaaaa").name)
        assertEquals("Own description", byKey.getValue("aaaaaaaaaaa").description)
        assertEquals("First stream title", byKey.getValue("bbbbbbbbbbb").name)
        assertEquals("First available description", byKey.getValue("bbbbbbbbbbb").description)
        assertNull(byKey.getValue("ccccccccccc").description)
        assertEquals("Useful details", byKey.getValue("ddddddddddd").description)
        assertEquals("Description used as title", byKey.getValue("eeeeeeeeeee").name)
        assertNull(byKey.getValue("eeeeeeeeeee").description)
        assertEquals("Legacy extras", byKey.getValue("https://example.invalid/legacy.mp4").description)
        val stream = byKey.getValue("https://example.invalid/stream.m3u8")
        assertEquals("Direct extras", stream.description)
        assertNull(stream.thumbnail)
        assertTrue(result.trailers.take(2).all { it.url != null })
        assertFalse(byKey.keys.any { it.startsWith("file:") || it.contains("youtube.com/watch") })
    }

    @Test
    fun duplicateStreamRowsFillMissingDescriptionWithoutChangingFirstTitleThumbnailOrOrder() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id":"tt1234567","type":"movie","name":"Fixture",
                "trailers":[{"source":"lllllllllll","type":"Trailer","name":"Legacy title","description":"Legacy title"}],
                "trailerStreams":[
                  {"ytId":"fffffffffff","title":"Primary title","thumbnail":"https://example.invalid/first.jpg"},
                  {"ytId":"ggggggggggg","title":"Other title","description":"Original details"},
                  {"ytId":"fffffffffff","title":"Other row","description":" Primary title "},
                  {"ytId":"fffffffffff","description":"Useful later context","thumbnail":"https://example.invalid/later.jpg"},
                  {"ytId":"fffffffffff","description":"Do not replace previous context"},
                  {"ytId":"ggggggggggg","description":"Do not replace original details"},
                  {"ytId":"lllllllllll","description":"Legacy title"},
                  {"ytId":"lllllllllll","description":"Legacy later context"}
                ]
              }
            }
            """.trimIndent(),
        )
        assertEquals(listOf("lllllllllll", "fffffffffff", "ggggggggggg"), result.trailers.map { it.key })
        assertEquals("Legacy later context", result.trailers[0].description)
        val primary = result.trailers[1]
        assertEquals("Primary title", primary.name)
        assertEquals("https://example.invalid/first.jpg", primary.thumbnail)
        assertEquals("Useful later context", primary.description)
        assertEquals("Original details", result.trailers[2].description)
    }

    @Test
    fun legacyDisplayNameControlsDuplicateDescriptionWithoutChangingOriginalTitleFields() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id":"tt1234567","type":"movie","name":"Fixture",
                "trailers":[
                  {"source":"lllllllllll","type":"Trailer","name":"Raw title","displayName":"Localized title","description":"Localized title"}
                ],
                "trailerStreams":[
                  {"ytId":"lllllllllll","description":"Localized title"},
                  {"ytId":"lllllllllll","description":"Matching stream context"}
                ]
              }
            }
            """.trimIndent(),
        )
        val trailer = result.trailers.single()
        assertEquals("Raw title", trailer.name)
        assertEquals("Localized title", trailer.displayName)
        assertEquals("Matching stream context", trailer.description)
        assertEquals("Matching stream context", trailer.trailerSubtitleLabel())
    }

    @Test
    fun subtitleUsesPlainMultilineTextThenPublishedYearAndSuppressesTitleDuplicate() {
        val trailer = MetaTrailer("id", "key", "Original title", "YouTube", publishedAt = "2024-06-07")
        assertEquals("First line • Second line", trailer.copy(description = "  First line\n\n Second line  ").trailerSubtitleLabel())
        assertEquals("2024", trailer.copy(description = "  ").trailerSubtitleLabel())
        assertEquals("2024", trailer.copy(description = "Original title").trailerSubtitleLabel())
        assertNull(boundedTrailerDescription(" First line\n Second line ", "First line • Second line"))
        assertEquals("2024", trailer.copy(displayName = "Display title", description = "Display title").trailerSubtitleLabel())
        assertNull(trailer.copy(publishedAt = null).trailerSubtitleLabel())
        assertEquals("<b>plain text</b>", trailer.copy(description = "<b>plain text</b>").trailerSubtitleLabel())
    }

    @Test
    fun providerDescriptionIsBoundedWithoutSplittingUnicodeSurrogatePair() {
        assertEquals(512, boundedTrailerDescription("x".repeat(900), "Title")?.length)
        assertEquals("x".repeat(511), boundedTrailerDescription("x".repeat(511) + "😀", "Title"))
    }

    @Test
    fun tmdbFirstMergeOnlyFillsMissingDescriptionsAndPreservesOrderAndAllOtherFields() {
        val primary = MetaTrailer("tmdb", "same-key", "Official TMDB title", "YouTube", publishedAt = "2025-01-01", fromTmdb = true)
        val retained = MetaTrailer("primary2", "retained-key", "Primary second", "YouTube", description = "Primary description")
        val duplicate = MetaTrailer("addon", "same-key", "Different addon title", "YouTube", description = "Addon context")
        val otherDuplicate = retained.copy(id = "addon2", description = "Should not replace")
        val direct = MetaTrailer("direct", "https://example.invalid/direct.mp4", "Direct", "Direct", url = "https://example.invalid/direct.mp4", description = "Direct details")
        val merged = mergeTrailersWithDescriptions(listOf(primary, retained), listOf(duplicate, otherDuplicate, direct))
        assertEquals(listOf(primary.copy(description = "Addon context"), retained, direct), merged)
        assertSame(retained, merged[1])
        assertSame(direct, merged[2])
        assertSame(primary, mergeTrailersWithDescriptions(listOf(primary), listOf(duplicate.copy(description = "Official TMDB title"))).single())
    }
}
