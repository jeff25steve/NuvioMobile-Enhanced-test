package com.nuvio.app.features.streams

import com.nuvio.app.features.player.clearKeyLavfOptions
import com.nuvio.app.features.player.playbackLavfOptions
import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.PluginSubtitleResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class StreamClearKeysTest {

    private val kid = "00112233445566778899aabbccddeeff"
    private val key = "ffeeddccbbaa99887766554433221100"

    @Test
    fun `stream and plugin diagnostics redact ClearKey material and request headers`() {
        val hints = StreamBehaviorHints(
            proxyHeaders = StreamProxyHeaders(request = mapOf("Authorization" to "Bearer header-secret")),
            clearKeys = "$kid:$key",
        )
        val stream = StreamItem(
            name = "stream",
            addonName = "addon",
            addonId = "addon-id",
            url = "https://example.test/video?token=signed-secret",
            behaviorHints = hints,
        )
        val subtitle = StreamSubtitle(
            url = "https://example.test/subtitles?token=subtitle-secret",
            language = "en",
            headers = mapOf("Authorization" to "Bearer subtitle-header-secret"),
        )
        val pluginSubtitle = PluginSubtitleResult(
            url = "https://example.test/plugin-subtitles?token=plugin-subtitle-secret",
            language = "en",
            headers = mapOf("Authorization" to "Bearer plugin-subtitle-header-secret"),
        )
        val pluginResult = PluginRuntimeResult(
            title = "stream",
            url = "https://example.test/video?token=signed-secret",
            headers = mapOf("Authorization" to "Bearer header-secret"),
            subtitles = listOf(pluginSubtitle),
            clearKeys = "$kid:$key",
        )
        val diagnostics = listOf(
            hints.toString(),
            hints.proxyHeaders.toString(),
            stream.toString(),
            subtitle.toString(),
            pluginSubtitle.toString(),
            pluginResult.toString(),
        )

        diagnostics.forEach { diagnostic ->
            assertFalse(diagnostic.contains(key))
            assertFalse(diagnostic.contains(kid))
            assertFalse(diagnostic.contains("signed-secret"))
            assertFalse(diagnostic.contains("subtitle-secret"))
            assertFalse(diagnostic.contains("header-secret"))
        }
        assertTrue(stream.toString().contains("hasClearKeys=true"))
        assertTrue(pluginResult.toString().contains("hasClearKeys=true"))
    }

    @Test
    fun `addon streams accept the object and array and string shapes`() {
        val streams = StreamParser.parse(
            payload = """
                {"streams": [
                  {"url": "https://a/1.mpd", "behaviorHints": {"clearKeys": {"${kid.uppercase()}": "$key"}}},
                  {"url": "https://a/2.mpd", "behaviorHints": {"clearKeys": [
                    {"kid": "ABEiM0RVZneImaq7zN3u_w", "k": "_-7dzLuqmYh3ZlVEMyIRAA"},
                    {"kid": "broken", "k": "$key"}
                  ]}},
                  {"url": "https://a/3.mpd", "behaviorHints": {"clearKeys": "00112233-4455-6677-8899-aabbccddeeff:/+7dzLuqmYh3ZlVEMyIRAA=="}},
                  {"url": "https://a/4.mp4"}
                ]}
            """.trimIndent(),
            addonName = "Addon",
            addonId = "addon",
        )
        assertEquals(listOf("$kid:$key", "$kid:$key", "$kid:$key", null), streams.map { it.behaviorHints.clearKeys })
    }

    @Test
    fun `invalid or duplicate pairs are dropped`() {
        assertEquals("$kid:$key", JsonPrimitive(" $kid:$key , $kid:$key;nokey ").toStreamClearKeys())
        assertNull(Json.parseToJsonElement("""{"$kid": "0011"}""").toStreamClearKeys())
        assertNull(JsonPrimitive(42).toStreamClearKeys())
        assertNull(null.toStreamClearKeys())
    }

    @Test
    fun `conflicting keys for the same KID are rejected`() {
        val otherKey = "11223344556677889900aabbccddeeff"
        assertNull(JsonPrimitive("$kid:$key,$kid:$otherKey").toStreamClearKeys())
    }

    @Test
    fun `identical duplicate pairs collapse and oversized key sets are rejected`() {
        assertEquals("$kid:$key", JsonPrimitive("$kid:$key,$kid:$key").toStreamClearKeys())

        val oversized = (0..64).joinToString(",") { index ->
            "${index.toString(16).padStart(32, '0')}:$key"
        }
        assertNull(JsonPrimitive(oversized).toStreamClearKeys())
    }

    @Test
    fun `ClearKey HLS is detected from stream type or either playlist URL`() {
        assertTrue(isClearKeyHlsPlayback("$kid:$key", "hls", "https://cdn.test/video.mpd", null))
        assertTrue(isClearKeyHlsPlayback("$kid:$key", "dash", "https://cdn.test/video.m3u8?token=x", null))
        assertTrue(isClearKeyHlsPlayback("$kid:$key", "dash", "https://cdn.test/video.mpd", "https://cdn.test/audio.m3u8#track"))
        assertTrue(isClearKeyHlsPlayback("$kid:$key", "application/vnd.apple.mpegurl", "https://cdn.test/live", null))
    }

    @Test
    fun `ClearKey HLS detection ignores unencrypted or non HLS sources`() {
        assertFalse(isClearKeyHlsPlayback(null, "hls", "https://cdn.test/video.m3u8", null))
        assertFalse(isClearKeyHlsPlayback("   ", "hls", "https://cdn.test/video.m3u8", null))
        assertFalse(isClearKeyHlsPlayback("$kid:$key", "dash", "https://cdn.test/video.mpd", "https://cdn.test/audio.m4a"))
    }

    @Test
    fun `libmpv gets the pairs as an FFmpeg dictionary in mpv length quoting`() {
        val dict = "$kid=$key:${key}=$kid"
        assertEquals(
            "cenc_decryption_keys=%${dict.length}%$dict,decryption_keys=%${dict.length}%$dict",
            clearKeyLavfOptions("$kid:$key,$key:$kid"),
        )
    }

    @Test
    fun `a single pair is also given as the one-key options older FFmpeg builds read`() {
        val options = clearKeyLavfOptions("$kid:$key")
        assertEquals(true, options.endsWith(",cenc_decryption_key=$key,decryption_key=$key"))
        assertEquals(false, clearKeyLavfOptions("$kid:$key,$key:$kid").contains("decryption_key="))
    }

    @Test
    fun `ClearKey options preserve the normal playback protocol whitelist`() {
        val whitelist = "protocol_whitelist=[file,crypto,data,http,https,tcp,tls]"
        assertEquals(whitelist, playbackLavfOptions(null))
        assertEquals(
            "$whitelist,${clearKeyLavfOptions("$kid:$key")}",
            playbackLavfOptions("$kid:$key"),
        )
    }
}
