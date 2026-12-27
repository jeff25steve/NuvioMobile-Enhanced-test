package com.nuvio.app.features.livetv

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class LiveTvXmltvStreamingTest {
    private fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        GZIPOutputStream(bytes).use { it.write(text.encodeToByteArray()) }
    }.toByteArray()

    @Test
    fun largeGuideIsDeliveredBeforeTheLastRecordWithoutAnInflatedByteArray() {
        val xml = "<tv>" + "<channel id='news'/>".repeat(12_000) + "</tv>"
        var chunks = 0
        var position = 0
        readLiveTvGzip(gzip(xml), xml.length) { chunk ->
            assertTrue(chunk.length <= 64 * 1024)
            assertTrue(xml.startsWith(chunk, position))
            position += chunk.length
            chunks++
        }
        assertTrue(chunks > 1)
        assertEquals(xml.length, position)
    }

    @Test
    fun byteLimitAppliesBeforeDecodingEvenInsideUtf8() {
        val text = "a".repeat(65_535) + "📺 & télévision"
        val bytes = text.encodeToByteArray()
        for (limit in listOf(0, 1, 65_535, 65_536, 65_537, 65_538, bytes.size, bytes.size + 1)) {
            val actual = buildString { readLiveTvGzip(gzip(text), limit) { append(it) } }
            assertEquals(bytes.decodeToString(endIndex = minOf(limit, bytes.size)), actual)
        }
    }

    @Test
    fun splitTagsAndLateChannelMetadataProduceTheSameGuide() {
        val program = """<programme channel="News.us" start="20260101000000 +0000"><title>Night 📺</title></programme>"""
        val xml = "<tv><channel-list/><programmeX/>" + program +
            """<channel id="News.us"><display-name>News &amp; More HD</display-name></channel>""" +
            """<programme channel='News.us' start='20260101010000 +0000'><title>Morning</title></programme></tv>"""
        val expected = parseXmltvGuide(xml, 0, Long.MAX_VALUE)
        assertEquals(listOf("Night 📺", "Morning"), expected.programsByEpgKey.getValue("news.us").map { it.title })
        assertEquals("news.us", expected.epgKeysByName["newsmore"])
        for (split in 0..xml.length) {
            val parser = XmltvGuideParser(0, Long.MAX_VALUE)
            parser.accept(xml.take(split))
            assertEquals(expected, parser.finish(xml.drop(split)), "split at $split")
        }
        assertEquals(expected, parseGzippedXmltvGuide(gzip(xml), 0, Long.MAX_VALUE))
    }

    @Test
    fun completeRecordsSurviveTruncationButBrokenChecksumIsNotSilenced() {
        val description = "Télévision 📺 ".repeat(9_000)
        val xml = """<tv><channel id="One.ca"/><programme channel="One.ca" start="20260101000000 +0000"><title>One &amp; Two</title><desc>$description</desc></programme><programme channel="One.ca" start="20260101010000 +0000"><title>Incomplete"""
        val expected = LiveTvEpgProgram(
            title = "One & Two",
            startMillis = 1_767_225_600_000L,
            endMillis = 1_767_229_200_000L,
            description = description.trim(),
        )
        val bytes = gzip(xml)
        val truncated = parseGzippedXmltvGuide(bytes.copyOf(bytes.size - 4), 0, Long.MAX_VALUE)
        assertEquals(mapOf("one.ca" to listOf(expected)), truncated.programsByEpgKey)
        assertEquals("one.ca", truncated.epgKeysByName["one"])
        bytes[bytes.size - 8] = (bytes[bytes.size - 8].toInt() xor 1).toByte()
        assertFailsWith<ZipException> { parseGzippedXmltvGuide(bytes, 0, Long.MAX_VALUE) }
    }

    @Test
    fun finalChunkCompletesEarlierRecordsAndIgnoresUnfinishedTails() {
        val parser = XmltvGuideParser(0, Long.MAX_VALUE)
        parser.accept("""<programme channel="one" start="20260101000000 +0000"><title>One</title></prog""")
        val tail = """ramme><channel id="two"><programme channel="two">""" + "x".repeat(256 * 1024)
        val guide = parser.finish(tail)
        assertEquals(setOf("one"), guide.programsByEpgKey.keys)
        assertEquals("One", guide.programsByEpgKey.getValue("one").single().title)
        assertTrue(guide.epgKeysByName.isEmpty())
    }

    @Test
    fun tinyFragmentsPreserveDuplicatePrecedenceOffsetsWindowsAndChannelAliases() {
        val xml = """
            <tv>
            <channel id="A.us"><display-name>Local HD</display-name></channel>
            <channel id="B.us"><display-name>Local</display-name></channel>
            <programme channel="A.us" start="20260101010000 +0100"><title>First</title></programme>
            <programme channel="A.us" start="20260101000000 +0000"><title>Duplicate</title></programme>
            <programme channel="B.us" start="20260101010000 +0000"><title>Outside</title></programme>
            <programme channel="A.us" start="20260101003000 +0000"><title>Second</title></programme>
            </tv>
        """.trimIndent()
        val midnight = 1_767_225_600_000L
        val parser = XmltvGuideParser(midnight, midnight + 1_800_000)
        xml.forEach { parser.accept(it.toString()) }
        val result = parser.finish()
        assertEquals("a.us", result.epgKeysByName["local"])
        assertEquals(setOf("a.us"), result.programsByEpgKey.keys)
        assertEquals(
            listOf(
                LiveTvEpgProgram("First", midnight, midnight + 1_800_000),
                LiveTvEpgProgram("Second", midnight + 1_800_000, midnight + 5_400_000),
            ),
            result.programsByEpgKey["a.us"],
        )
    }
}
