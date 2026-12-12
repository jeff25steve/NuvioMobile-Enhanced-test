package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StreamParserTest {

    @Test
    fun `parse accepts NZB-only streams without exposing the NZB URL in diagnostics`() {
        val stream = StreamParser.parse(
            payload = """
                {
                  "streams": [
                    {
                      "name": "1080p Usenet",
                      "nzbUrl": "https://indexer.example/get?id=123&apikey=private-secret",
                      "servers": ["news.example:563"],
                      "fileMustInclude": "1080p",
                      "description": "A Usenet release"
                    }
                  ]
                }
            """.trimIndent(),
            addonName = "Built-in Usenet",
            addonId = "builtin.usenet",
        ).single()

        assertTrue(stream.isUsenet)
        assertEquals("https://indexer.example/get?id=123&apikey=private-secret", stream.nzbUrl)
        assertEquals(listOf("news.example:563"), stream.nzbServers)
        assertEquals("1080p", stream.fileMustInclude)
        assertFalse(stream.shouldOpenExternally)
        assertFalse(stream.toString().contains("private-secret"))
    }

    @Test
    fun `parse keeps bingeGroup and explicit notWebReady`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://example.com/video.mp4",
                      "name": "1080p",
                      "behaviorHints": {
                        "bingeGroup": "addon-1080p",
                        "notWebReady": true
                      }
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        val stream = streams.single()
        assertEquals("addon-1080p", stream.behaviorHints.bingeGroup)
        assertTrue(stream.behaviorHints.notWebReady)
    }

    @Test
    fun `parse forces notWebReady when proxyHeaders are provided`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://example.com/video.m3u8",
                      "name": "Proxy stream",
                      "behaviorHints": {
                        "proxyHeaders": {
                          "request": {
                            "User-Agent": "Stremio"
                          }
                        }
                      }
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        val stream = streams.single()
        assertTrue(stream.behaviorHints.notWebReady)
        val requestHeaders = stream.behaviorHints.proxyHeaders?.request
        assertNotNull(requestHeaders)
        assertEquals("Stremio", requestHeaders["User-Agent"])
    }

    @Test
    fun `parse keeps notWebReady false when no proxyHeaders and no hint`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://example.com/video.mp4",
                      "name": "Direct"
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        val stream = streams.single()
        assertFalse(stream.behaviorHints.notWebReady)
    }

    @Test
    fun `parse keeps proxy response headers`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://example.com/video.mp4",
                      "behaviorHints": {
                        "proxyHeaders": {
                          "response": {
                            "content-type": "video/mp4",
                            "x-test": "ok"
                          }
                        }
                      }
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        val responseHeaders = streams.single().behaviorHints.proxyHeaders?.response
        assertNotNull(responseHeaders)
        assertEquals("video/mp4", responseHeaders["content-type"])
        assertEquals("ok", responseHeaders["x-test"])
    }

    @Test
    fun `parse filters non-string and blank proxy headers without changing key order`() {
        val stream = StreamParser.parse(
            payload =
                """
                {
                  "streams": [{
                    "url": "https://example.com/video.mp4",
                    "behaviorHints": {
                      "proxyHeaders": {
                        "request": {
                          "X-First": "one",
                          "X-Blank": " ",
                          "X-Second": "two",
                          "X-Number": 7,
                          "X-Boolean": true,
                          "X-Null": null,
                          "X-Object": {"nested": "ignored"}
                        }
                      }
                    }
                  }]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        ).single()

        val headers = stream.behaviorHints.proxyHeaders?.request
        assertNotNull(headers)
        assertEquals(listOf("X-First", "X-Second"), headers.keys.toList())
        assertEquals("one", headers["X-First"])
        assertEquals("two", headers["X-Second"])
    }

    @Test
    fun `parse keeps client resolve metadata without direct URL`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "name": "Instant",
                      "clientResolve": {
                        "type": "debrid",
                        "infoHash": "abc123",
                        "fileIdx": 4,
                        "sources": ["udp://tracker.example"],
                        "torrentName": "Movie Pack",
                        "filename": "Movie.2024.2160p.mkv",
                        "service": "torbox",
                        "isCached": true,
                        "stream": {
                          "raw": {
                            "size": 1610612736,
                            "indexer": "Indexer",
                            "parsed": {
                              "parsed_title": "Movie",
                              "year": 2024,
                              "resolution": "2160p",
                              "hdr": ["DV"],
                              "audio": ["Atmos"],
                              "episodes": [1, 2],
                              "bit_depth": "10bit"
                            }
                          }
                        }
                      }
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Debrid Fixture",
            addonId = "debrid:torbox",
        )

        val stream = streams.single()
        assertTrue(stream.isDirectDebridStream)
        assertFalse(stream.isTorrentStream)
        assertEquals("abc123", stream.clientResolve?.infoHash)
        assertEquals(4, stream.clientResolve?.fileIdx)
        assertEquals("udp://tracker.example", stream.clientResolve?.sources?.single())
        assertEquals("2160p", stream.clientResolve?.stream?.raw?.parsed?.resolution)
        assertEquals(listOf(1, 2), stream.clientResolve?.stream?.raw?.parsed?.episodes)
    }

    @Test
    fun `parse trims source URLs and rejects blank or non-string source fields`() {
        val streams = StreamParser.parse(
            payload = """
                {
                  "streams": [
                    {"url": "  https://example.com/video.mp4  "},
                    {"url": "   "},
                    {"url": 42},
                    {"infoHash": "  abc123  "},
                    {"externalUrl": "  https://example.com/watch  "}
                  ]
                }
            """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        assertEquals(3, streams.size)
        assertEquals("https://example.com/video.mp4", streams[0].url)
        assertEquals("abc123", streams[1].infoHash)
        assertEquals("https://example.com/watch", streams[2].externalUrl)
    }

    @Test
    fun `parse keeps addon-declared streamType`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://cdn.example.com/playlist?token=abc",
                      "name": "1080p",
                      "type": "hls"
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        assertEquals("hls", streams.single().streamType)
    }

    @Test
    fun `parse keeps stream subtitles and skips invalid entries`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://example.com/video.m3u8",
                      "subtitles": [
                        {"url": "https://example.com/episode.srt", "lang": "eng", "label": "Synced English"},
                        null,
                        {"url": {}},
                        {"url": " "},
                        {"url": "https://example.com/unknown.vtt"}
                      ]
                    },
                    {"url": "https://example.com/another-video.mp4"}
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        assertEquals(
            listOf(
                StreamSubtitle(url = "https://example.com/episode.srt", language = "eng", name = "Synced English"),
                StreamSubtitle(url = "https://example.com/unknown.vtt", language = "und"),
            ),
            streams[0].externalSubtitles,
        )
        assertTrue(streams[1].externalSubtitles.isEmpty())
    }


    @Test
    fun `parse normalizes streamType casing and whitespace`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://cdn.example.com/playlist?token=abc",
                      "name": "1080p",
                      "type": " HLS "
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        assertEquals("hls", streams.single().streamType)
    }

    @Test
    fun `normalizeStreamType trims lowercases and blanks to null`() {
        assertEquals("hls", normalizeStreamType(" Hls "))
        assertEquals("dash", normalizeStreamType("DASH"))
        assertEquals(null, normalizeStreamType("   "))
        assertEquals(null, normalizeStreamType(""))
        assertEquals(null, normalizeStreamType(null))
    }

    @Test
    fun `parse leaves streamType null when addon omits it`() {
        val streams = StreamParser.parse(
            payload =
                """
                {
                  "streams": [
                    {
                      "url": "https://example.com/video.mp4",
                      "name": "1080p"
                    }
                  ]
                }
                """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        )

        assertEquals(null, streams.single().streamType)
    }

    @Test
    fun `parse keeps a stream whose only source is ytId`() {
        val stream = StreamParser.parse(
            payload = """{"streams":[{"ytId":"dQw4w9WgXcQ","name":"YouTube"}]}""",
            addonName = "Addon",
            addonId = "addon.id",
        ).single()

        assertEquals("dQw4w9WgXcQ", stream.ytId)
        assertEquals("dQw4w9WgXcQ", stream.youTubeIdToResolve)
        assertEquals("YouTube", stream.name)
        assertEquals(null, stream.url)
        assertTrue(stream.isSelectableForPlayback(debridEnabled = false))
    }

    @Test
    fun `parse trims ytId and drops a blank one`() {
        val streams = StreamParser.parse(
            payload = """{"streams":[{"ytId":"  dQw4w9WgXcQ "},{"ytId":"   "},{"ytId":""}]}""",
            addonName = "Addon",
            addonId = "addon.id",
        )

        assertEquals(listOf("dQw4w9WgXcQ"), streams.map { it.ytId })
    }

    @Test
    fun `parse keeps ytId alongside a url without resolving it`() {
        val stream = StreamParser.parse(
            payload = """{"streams":[{"url":"https://example.com/video.mp4","ytId":"dQw4w9WgXcQ"}]}""",
            addonName = "Addon",
            addonId = "addon.id",
        ).single()

        assertEquals("dQw4w9WgXcQ", stream.ytId)
        assertEquals(null, stream.youTubeIdToResolve)
        assertEquals("https://example.com/video.mp4", stream.playableDirectUrl)
    }

    @Test
    fun `parse ignores non-primitive optional values without dropping a valid stream`() {
        val stream = StreamParser.parse(
            payload = """
                {
                  "streams": [{
                    "url": "https://example.com/video.mp4",
                    "name": {"unexpected": "object"},
                    "description": ["unexpected"],
                    "fileIdx": {"unexpected": 1},
                    "sources": ["udp://tracker.example", {"unexpected": "object"}, null],
                    "clientResolve": {
                      "type": {"unexpected": "object"},
                      "fileIdx": [],
                      "sources": ["udp://nested.example", {"unexpected": "object"}],
                      "stream": {
                        "raw": {
                          "parsed": {
                            "seasons": [1, {"unexpected": 2}, 3],
                            "episodes": [2, {"unexpected": 3}, 4]
                          }
                        }
                      }
                    },
                    "behaviorHints": {
                      "bingeGroup": {"unexpected": "object"},
                      "videoSize": [],
                      "notWebReady": {"unexpected": "object"}
                    }
                  }]
                }
            """.trimIndent(),
            addonName = "Addon",
            addonId = "addon.id",
        ).single()

        assertEquals(null, stream.name)
        assertEquals(null, stream.description)
        assertEquals(null, stream.fileIdx)
        assertEquals(listOf("udp://tracker.example"), stream.sources)
        assertEquals(null, stream.clientResolve?.type)
        assertEquals(null, stream.clientResolve?.fileIdx)
        assertEquals(listOf("udp://nested.example"), stream.clientResolve?.sources)
        assertEquals(listOf(1, 3), stream.clientResolve?.stream?.raw?.parsed?.seasons)
        assertEquals(listOf(2, 4), stream.clientResolve?.stream?.raw?.parsed?.episodes)
        assertEquals(null, stream.behaviorHints.bingeGroup)
        assertEquals(null, stream.behaviorHints.videoSize)
        assertFalse(stream.behaviorHints.notWebReady)
    }
}
