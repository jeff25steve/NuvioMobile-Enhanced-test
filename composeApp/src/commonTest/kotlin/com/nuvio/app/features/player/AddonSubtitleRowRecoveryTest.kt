package com.nuvio.app.features.player

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun explicitProviderLabelDistinguishesOpaqueSubtitleIdsAndForcedTracks() = runBlocking {
        val result = parse("""
            {"subtitles":[
              {"id":"a1","url":"https://example.test/one.srt","lang":"eng","label":" English [Forced] "},
              {"id":"a2","url":"https://example.test/two.srt","lang":"eng","label":"English (Non-Forced)"},
              {"id":"a3","url":"https://example.test/three.srt","lang":"eng","label":"English Unforced"},
              {"id":"a4","url":"https://example.test/four.srt","lang":"eng","label":"Forced: No"},
              {"id":"a5","url":"https://example.test/five.srt","lang":"eng","label":"English SDH"}
            ]}
        """)
        assertEquals(listOf("English [Forced]", "English (Non-Forced)", "English Unforced", "Forced: No", "English SDH"), result.map { it.label })
        assertTrue(addonSubtitleIsForced(result[0]))
        assertTrue(result.drop(1).none(::addonSubtitleIsForced))
        assertTrue(result.all { it.language == "en" })
    }

    @Test
    fun nonStringProviderUrlAndLanguageCannotMasqueradeAsValidText() = runBlocking {
        val result = parse("""
            {"subtitles":[
              {"id":"bad-boolean","url":true,"lang":"en"},
              {"id":"bad-number","url":123,"lang":"en"},
              {"id":42,"url":"https://example.test/valid.srt","lang":false,"language":"fr","label":" French SDH "},
              {"id":"fallback-id","url":"https://example.test/fallback.srt","lang":"en","label":{}}
            ]}
        """)
        assertEquals(listOf("42", "fallback-id"), result.map { it.id })
        assertEquals(listOf("fr", "en"), result.map { it.language })
        assertEquals(listOf("French SDH", "fallback-id"), result.map { it.label })
        assertFalse(addonSubtitleIsForced(result.first()))
    }

    private suspend fun parse(json: String): List<AddonSubtitle> =
        parseAddonSubtitles(json.trimIndent(), request) { language, addon -> "$language / $addon" }
}
