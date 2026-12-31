package com.nuvio.app.features.streams

import com.nuvio.app.features.player.SubtitleAddonRequest
import com.nuvio.app.features.player.parseAddonSubtitles
import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.PluginScraper
import com.nuvio.app.features.plugins.PluginSubtitleResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class RemoteSubtitleIngressTest {
    private val valid = listOf(
        "https://fixture.invalid/caption.srt?signature=a%2Bb%3D&dup=x&dup=y#chapter",
        "http://127.0.0.1:8080/local-addon.vtt",
        "https://[::1]:8443/caption.ass",
    )
    private val invalid = listOf(
        "file:///fixture/private.srt",
        "content://fixture.provider/caption",
        "android.resource://fixture.package/caption",
        "/fixture/private.srt",
        "relative/caption.srt",
        "//fixture.invalid/caption.srt",
        "data:text/plain,caption",
        "nuvio-subtitle://external-v1",
        "https:///caption.srt",
        "https://",
        "https://fixture.invalid:99999/caption.srt",
        "https://fixture.invalid/bad%zz.srt",
        "https://fixture.invalid/line\nbreak.srt",
        "https://fixture.invalid/back\\slash.srt",
    )
    private val rows = valid.take(1) + invalid + valid.drop(1)

    private fun rowsJson() = buildJsonArray {
        rows.forEachIndexed { index, url ->
            add(buildJsonObject {
                put("id", "row-$index")
                put("url", url)
                put("lang", "en")
                put("label", "Fixture")
            })
        }
    }

    @Test
    fun remoteStreamSubtitleRowsRejectNonNetworkTargetsWithoutDroppingValidSiblings() {
        val payload = buildJsonObject {
            put("streams", buildJsonArray {
                add(buildJsonObject {
                    put("url", "https://fixture.invalid/video.mp4")
                    put("subtitles", rowsJson())
                })
            })
        }.toString()
        val stream = StreamParser.parse(payload, "Fixture", "addon.fixture").single()
        assertEquals(valid, stream.externalSubtitles.map { it.url })
        assertEquals(List(valid.size) { "en" }, stream.externalSubtitles.map { it.language })
    }

    @Test
    fun remoteAddonSubtitleRowsRejectNonNetworkTargetsWithoutRewritingSignedUrls() = runTest {
        val payload = buildJsonObject { put("subtitles", rowsJson()) }.toString()
        val request = SubtitleAddonRequest("https://fixture.invalid/subtitles", "fixture", "Fixture")
        val result = parseAddonSubtitles(payload, request) { language, addon -> "$language / $addon" }
        assertEquals(valid, result.map { it.url })
        assertEquals(List(valid.size) { "en" }, result.map { it.language })
    }

    @Test
    fun remotePluginSubtitleRowsRejectNonNetworkTargetsButRetainExplicitSubtitleHeaders() {
        val plugin = PluginScraper(
            id = "fixture",
            repositoryUrl = "https://fixture.invalid/repository",
            name = "Fixture",
            description = "",
            version = "1",
            filename = "fixture.js",
            supportedTypes = listOf("movie"),
            enabled = true,
            manifestEnabled = true,
            code = "",
        )
        val headers = mapOf("X-Fixture" to "synthetic")
        val result = PluginRuntimeResult(
            title = "Fixture",
            url = "https://fixture.invalid/video.mp4",
            subtitles = rows.map { PluginSubtitleResult(it, "en", "Fixture", headers) },
        ).toStreamItem(plugin)
        assertEquals(valid, result.externalSubtitles.map { it.url })
        assertEquals(List(valid.size) { headers }, result.externalSubtitles.map { it.headers })
    }
}
