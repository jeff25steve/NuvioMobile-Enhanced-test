package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

class DownloadSubtitleManifestPrivacyTest {
    private fun sanitizeDownloadSubtitleManifest(raw: String): String =
        admitDownloadSubtitleManifest(raw).rewritten ?: raw
    @Test
    fun legacySignedSourceIsRemovedAndExactLocalMetadataPreserved() {
        val url = "https://example.invalid/sub.srt?token=fixture-secret-only"
        val raw = """{"complete":true,"tracks":[{"sourceUrl":"$url","fileName":"0.srt","language":"en","name":"English"}],"futureField":{"keep":true}}"""
        val clean = sanitizeDownloadSubtitleManifest(raw)
        assertFalse(clean.contains("fixture-secret-only"))
        assertFalse(clean.contains("sourceUrl"))
        val root = Json.parseToJsonElement(clean).jsonObject
        val row = root.getValue("tracks").jsonArray.single().jsonObject
        assertEquals(downloadSubtitleSourceIdentity(url), row.getValue("sourceIdentity").jsonPrimitive.content)
        assertEquals("0.srt", row.getValue("fileName").jsonPrimitive.content)
        assertEquals("en", row.getValue("language").jsonPrimitive.content)
        assertEquals("English", row.getValue("name").jsonPrimitive.content)
        assertEquals("true", root.getValue("complete").jsonPrimitive.content)
        assertTrue(root.containsKey("futureField"))
        assertEquals(clean, sanitizeDownloadSubtitleManifest(clean))
    }

    @Test
    fun identityUsesExactUrlSpellingAndClosedLowerHex() {
        val url = "https://example.invalid/sub.srt?token=fixture%2Bvalue"
        val identity = downloadSubtitleSourceIdentity(url)
        assertEquals(64, identity.length)
        assertEquals("dc028bc85dfee8be6a511d9a0952fa4e90a542e8c6d36fca0d22018e061e0d32", identity)
        assertTrue(identity.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(identity, downloadSubtitleSourceIdentity(url))
        assertNotEquals(identity, downloadSubtitleSourceIdentity(url.replace("%2B", "+")))
        assertNotEquals(identity, downloadSubtitleSourceIdentity(url.replace("fixture", "other")))
    }

    @Test
    fun malformedIdentityIsNeverRetainedAndValidLegacySourceTakesPrecedence() {
        val raw = """{"tracks":[{"sourceIdentity":"fixture-secret-only","fileName":"0.srt","language":"en"},{"sourceUrl":"https://example.invalid/sub","sourceIdentity":"malformed","fileName":"1.srt","language":"fr"}]}"""
        val clean = sanitizeDownloadSubtitleManifest(raw)
        assertFalse(clean.contains("fixture-secret-only"))
        assertFalse(clean.contains("malformed"))
        assertFalse(clean.contains("sourceUrl"))
        val rows = Json.parseToJsonElement(clean).jsonObject.getValue("tracks").jsonArray
        assertFalse(rows[0].jsonObject.containsKey("sourceIdentity"))
        assertEquals("0.srt", rows[0].jsonObject.getValue("fileName").jsonPrimitive.content)
        assertEquals(downloadSubtitleSourceIdentity("https://example.invalid/sub"), rows[1].jsonObject.getValue("sourceIdentity").jsonPrimitive.content)
    }

    @Test
    fun cleanManifestIsByteIdenticalWithoutRewrite() {
        val hash = downloadSubtitleSourceIdentity("https://example.invalid/sub")
        val clean = """{ "complete": false, "tracks": [{"sourceIdentity":"$hash","fileName":"0.srt","language":"en"}] }"""
        assertEquals(clean, sanitizeDownloadSubtitleManifest(clean))
    }

    @Test
    fun staleLegacyRewriteCannotReplaceANewerManifestAndCurrentRewriteOccursOnce() {
        val old = """{"tracks":[{"sourceUrl":"https://example.invalid/old","fileName":"0.srt","language":"en"}]}"""
        val clean = sanitizeDownloadSubtitleManifest(old)
        val newer = """{"complete":true,"tracks":[]}"""
        var stored = old
        var writes = 0
        val read = { stored }
        val write: (String) -> Unit = { stored = it; writes++ }
        DownloadSubtitleManifestIo.withDirectory("fixture-dir") { stored = newer }
        assertFalse(DownloadSubtitleManifestIo.rewriteIfCurrent("fixture-dir", old, clean, read, write))
        assertEquals(newer, stored)
        assertEquals(0, writes)
        DownloadSubtitleManifestIo.withDirectory("fixture-dir") { stored = old }
        assertTrue(DownloadSubtitleManifestIo.rewriteIfCurrent("fixture-dir", old, clean, read, write))
        assertFalse(DownloadSubtitleManifestIo.rewriteIfCurrent("fixture-dir", old, clean, read, write))
        assertEquals(clean, stored)
        assertEquals(1, writes)
    }

    @Test
    fun removedOrMovedLegacySnapshotCannotRecreateTheOldDirectory() {
        val old = """{"tracks":[{"sourceUrl":"https://example.invalid/old","fileName":"0.srt","language":"en"}]}"""
        val clean = sanitizeDownloadSubtitleManifest(old)
        var source: String? = old
        var target: String? = null
        var writes = 0
        DownloadSubtitleManifestIo.withDirectories("source-dir", "target-dir") {
            target = source
            source = null
        }
        assertFalse(DownloadSubtitleManifestIo.rewriteIfCurrent("source-dir", old, clean, { source }) {
            source = it; writes++
        })
        assertEquals(old, target)
        assertEquals(null, source)
        DownloadSubtitleManifestIo.withDirectory("target-dir") { target = null }
        assertFalse(DownloadSubtitleManifestIo.rewriteIfCurrent("target-dir", old, clean, { target }) {
            target = it; writes++
        })
        assertEquals(null, target)
        assertEquals(0, writes)
    }
}
