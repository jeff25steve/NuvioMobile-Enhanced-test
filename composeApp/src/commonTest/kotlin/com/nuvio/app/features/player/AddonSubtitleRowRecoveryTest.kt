package com.nuvio.app.features.player

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class AddonSubtitleRowRecoveryTest {
    private val request = SubtitleAddonRequest("https://example.test/subtitles", "provider", "Provider")

    @Test
    fun malformedUrlDoesNotDiscardOtherSubtitleRows() = runBlocking {
        val result = parse("""
            {"subtitles":[
              {"id":"first","url":"https://example.test/first.srt","lang":"en"},
              {"id":"broken","url":{"unexpected":"shape"},"lang":"en"},
              {"id":"second","url":"https://example.test/second.srt","lang":"fr"}
            ]}
        """)
        assertEquals(listOf("first", "second"), result.map { it.id })
        assertEquals(listOf("en", "fr"), result.map { it.language })
    }

    @Test
    fun malformedOptionalFieldsUseExistingFallbacks() = runBlocking {
        val result = parse("""
            {"subtitles":[
              null,
              {"id":["unexpected"],"url":"https://example.test/fallback.srt","lang":{},"language":"en"},
              {"id":42,"url":"https://example.test/numeric.srt","lang":"fr"}
            ]}
        """)
        assertEquals(listOf("provider_1", "42"), result.map { it.id })
        assertEquals(listOf("en", "fr"), result.map { it.language })
        assertEquals(listOf("en / Provider", "fr / Provider"), result.map { it.display })
    }

    @Test
    fun validRowsRetainTrimmedIdsLabelsAndOrder() = runBlocking {
        val result = parse("""
            {"subtitles":[
              {"id":" English SDH ","url":" https://example.test/sdh.srt ","lang":"en"},
              {"id":null,"url":"https://example.test/unknown.srt"},
              {"url":" "}
            ]}
        """)
        assertEquals(listOf("English SDH", "provider_1"), result.map { it.id })
        assertEquals(listOf("English SDH", null), result.map { it.label })
        assertEquals(listOf("https://example.test/sdh.srt", "https://example.test/unknown.srt"), result.map { it.url })
    }

    private suspend fun parse(json: String): List<AddonSubtitle> =
        parseAddonSubtitles(json.trimIndent(), request) { language, addon -> "$language / $addon" }
}
