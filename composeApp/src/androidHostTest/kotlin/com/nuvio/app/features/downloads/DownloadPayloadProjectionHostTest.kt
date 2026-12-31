package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class DownloadPayloadProjectionHostTest {
    private val ownerA = DownloadProfileOwner(1, "account", "a")
    private val ownerB = DownloadProfileOwner(2, "account", "b")

    private fun item(index: Int) = DownloadItem(
        id = "episode-$index",
        contentType = "series",
        parentMetaId = "series-$index",
        parentMetaType = "series",
        videoId = "video-$index",
        title = "Quote \" / braces {[]} / backslash \\ / emoji \uD83C\uDFAC /\n $index",
        seasonNumber = 1,
        episodeNumber = index + 1,
        streamTitle = "Original / 4K HDR",
        providerName = "demo",
        sourceUrl = "https://example.test/SECRET",
        sourceHeaders = mapOf("Authorization" to "SECRET"),
        fileName = "$index.mkv",
        status = if (index < 5) DownloadStatus.Downloading else DownloadStatus.Completed,
        createdAtEpochMs = index.toLong(),
        updatedAtEpochMs = index.toLong(),
    )

    private class Encoder(maxRows: Int = 2_048, maxCharacters: Int = 524_288) {
        var rowCalls = 0
        var fullCalls = 0
        var writes = 0
        var lastPayload = ""
        val projection = DownloadPayloadProjection(
            encodeAll = { items ->
                fullCalls++
                rowCalls += items.size
                DownloadsCodec.encodeItems(items)
            },
            encodeRow = { item -> rowCalls++; DownloadsCodec.encodeItem(item) },
            minRows = 0,
            maxRows = maxRows,
            maxCharacters = maxCharacters,
        )

        fun save(owner: DownloadProfileOwner, before: List<DownloadItem>, after: List<DownloadItem>) {
            projection.persistReplacement(owner, before, after, isCurrent = { true }) { payload ->
                writes++
                lastPayload = payload
            }
            assertEquals(DownloadsCodec.encodeItems(after), lastPayload)
            assertFalse("SECRET" in lastPayload)
        }
    }

    private fun replace(rows: List<DownloadItem>, index: Int, update: (DownloadItem) -> DownloadItem) =
        rows.toMutableList().also { it[index] = update(it[index]) }

    @Test
    fun largeLibraryFiveTransfersEncodeOnlyChangedRowsAfterOneCanonicalBuild() {
        val encoder = Encoder()
        var rows: List<DownloadItem> = List(600, ::item)
        repeat(150) { event ->
            val next = replace(rows, event % 5) {
                it.copy(downloadedBytes = (event + 1L) * 1024, updatedAtEpochMs = event + 1000L)
            }
            encoder.save(ownerA, rows, next)
            rows = next
        }
        assertEquals(150, encoder.writes)
        assertEquals(1, encoder.fullCalls)
        assertEquals(749, encoder.rowCalls)
    }

    @Test
    fun ownerAndStructuralReplacementNeverReuseStalePayload() {
        val encoder = Encoder()
        var rows: List<DownloadItem> = List(10, ::item)
        val first = replace(rows, 0) { it.copy(downloadedBytes = 10L) }
        encoder.save(ownerA, rows, first)
        rows = first
        val second = replace(rows, 2) { it.copy(downloadedBytes = 100L) }
        encoder.save(ownerB, rows, second)
        rows = second
        val structural = rows.toMutableList().also {
            it[0] = it[0].copy(title = "replacement")
            it[1] = it[1].copy(title = "another")
        }
        encoder.save(ownerB, rows, structural)
        rows = structural
        val final = replace(rows, 0) { it.copy(status = DownloadStatus.Failed, errorMessage = "https://example.test/SECRET") }
        encoder.save(ownerB, rows, final)
        assertEquals(3, encoder.fullCalls)
        assertEquals(31, encoder.rowCalls)
        assertEquals(4, encoder.writes)
    }

    @Test
    fun boundsAndExplicitClearUseCanonicalFallback() {
        val encoder = Encoder(maxRows = 2, maxCharacters = 5_000)
        var rows: List<DownloadItem> = List(3, ::item)
        repeat(2) { position ->
            val next = replace(rows, position) { it.copy(downloadedBytes = position + 5L) }
            encoder.save(ownerA, rows, next)
            rows = next
        }
        val bounded = Encoder(maxRows = 6, maxCharacters = 20)
        val replacement = replace(rows, 0) { it.copy(title = "changed") }
        bounded.save(ownerA, rows, replacement)
        val next = replace(replacement, 0) { it.copy(title = "again") }
        bounded.save(ownerA, replacement, next)
        assertEquals(2, encoder.fullCalls)
        assertEquals(2, bounded.fullCalls)
        val cleared = Encoder()
        cleared.save(ownerA, rows, replacement)
        cleared.projection.clear()
        cleared.save(ownerA, replacement, next)
        assertEquals(2, cleared.fullCalls)
    }

    @Test
    fun failedPersistenceDoesNotAdmitUncommittedSnapshot() {
        val encoder = Encoder()
        val rows = List(4, ::item)
        val first = replace(rows, 0) { it.copy(downloadedBytes = 10L) }
        encoder.save(ownerA, rows, first)
        val failed = replace(first, 1) { it.copy(downloadedBytes = 20L) }
        assertFailsWith<IllegalStateException> {
            encoder.projection.persistReplacement(ownerA, first, failed, isCurrent = { true }) { error("storage") }
        }
        val retry = replace(failed, 2) { it.copy(downloadedBytes = 30L) }
        encoder.save(ownerA, failed, retry)
        assertEquals(2, encoder.fullCalls)
    }

    @Test
    fun onlyProgressFieldsMayReuseVoiceMetadataFingerprint() {
        val row = item(0)
        assertTrue(isDownloadProgressOnlyChange(row, row.copy(downloadedBytes = 42, totalBytes = 100, updatedAtEpochMs = 5)))
        assertFalse(isDownloadProgressOnlyChange(row, row.copy(status = DownloadStatus.Completed)))
        val paused = row.copy(status = DownloadStatus.Paused)
        assertFalse(isDownloadProgressOnlyChange(paused, paused.copy(updatedAtEpochMs = 20L)))
        assertFalse(isDownloadProgressOnlyChange(row, row.copy(title = "new")))
        assertFalse(isDownloadProgressOnlyChange(row, row.copy(parentMetaId = "new")))
        assertFalse(isDownloadProgressOnlyChange(row, row.copy(episodeNumber = 42)))
        assertFalse(isDownloadProgressOnlyChange(row, row.copy(sourceHeaders = emptyMap())))
    }

    @Test
    fun variableWidthAndEscapedRowsKeepCanonicalOffsetsExact() {
        val encoder = Encoder()
        var rows: List<DownloadItem> = List(48, ::item)
        val random = kotlin.random.Random(2026)
        repeat(300) { event ->
            val index = random.nextInt(rows.size)
            val next = replace(rows, index) {
                it.copy(
                    title = if (event % 3 == 0) "" else "x".repeat(event % 64) + "{[]} \\ \" \n \u0001 \uD83C\uDFAC",
                    downloadedBytes = event.toLong(),
                )
            }
            encoder.save(ownerA, rows, next)
            rows = next
        }
        assertEquals(1, encoder.fullCalls)
        assertEquals(347, encoder.rowCalls)
    }

    @Test
    fun reentrantClearAndEqualButDifferentSnapshotCannotRetainOldAuthority() {
        var fullCalls = 0
        val projection = DownloadPayloadProjection(
            encodeAll = { fullCalls++; DownloadsCodec.encodeItems(it) },
            encodeRow = DownloadsCodec::encodeItem,
            minRows = 0,
        )
        val before = List(5, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        projection.persistReplacement(ownerA, before, first, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(first), it)
            projection.clear()
        }
        val second = replace(first, 1) { it.copy(downloadedBytes = 20L) }
        projection.persistReplacement(ownerA, first, second, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(second), it)
        }
        val equalDifferentSnapshot = second.toList()
        val third = replace(equalDifferentSnapshot, 2) { it.copy(downloadedBytes = 30L) }
        projection.persistReplacement(ownerA, equalDifferentSnapshot, third, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(third), it)
        }
        assertEquals(3, fullCalls)
    }

    @Test
    fun unexpectedEnvelopeNeverGetsSpliced() {
        var fullCalls = 0
        var rowCalls = 0
        fun full(items: Collection<DownloadItem>) =
            DownloadsCodec.encodeItems(items).replaceFirst("{", "{\"schema\":1,")
        val projection = DownloadPayloadProjection(
            encodeAll = { fullCalls++; full(it) },
            encodeRow = { rowCalls++; DownloadsCodec.encodeItem(it) },
            minRows = 0,
        )
        val before = List(5, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        projection.persistReplacement(ownerA, before, first, isCurrent = { true }) { assertEquals(full(first), it) }
        val second = replace(first, 0) { it.copy(downloadedBytes = 20L) }
        projection.persistReplacement(ownerA, first, second, isCurrent = { true }) { assertEquals(full(second), it) }
        assertEquals(2, fullCalls)
        assertEquals(0, rowCalls)
    }

    @Test
    fun scratchContainsNoPayloadBetweenCallsAndIsReleasedOnClearOrFallback() {
        val encoder = Encoder(maxCharacters = 5_000)
        val field = DownloadPayloadProjection::class.java.getDeclaredField("scratch").apply { isAccessible = true }
        val before = List(3, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        encoder.save(ownerA, before, first)
        assertEquals(null, field.get(encoder.projection))
        val second = replace(first, 1) { it.copy(downloadedBytes = 20L) }
        encoder.save(ownerA, first, second)
        val scratch = field.get(encoder.projection) as CharArray
        assertTrue(scratch.size <= 5_000)
        assertTrue(scratch.all { it == '\u0000' })
        // A payload that no longer fits must release the old buffer, even for the same owner.
        val oversized = replace(second, 2) { it.copy(title = "x".repeat(10_000)) }
        encoder.save(ownerA, second, oversized)
        assertEquals(null, field.get(encoder.projection))
        val restored = replace(oversized, 2) { it.copy(title = "small") }
        encoder.save(ownerA, oversized, restored)
        val third = replace(restored, 1) { it.copy(downloadedBytes = 30L) }
        encoder.save(ownerA, restored, third)
        assertTrue((field.get(encoder.projection) as CharArray).all { it == '\u0000' })
        encoder.projection.clear()
        assertEquals(null, field.get(encoder.projection))
    }

    @Test
    fun productionSmallQueueDoesNotRetainScratchOrPayload() {
        var rowCalls = 0
        var fullCalls = 0
        val projection = DownloadPayloadProjection(
            encodeAll = { fullCalls++; DownloadsCodec.encodeItems(it) },
            encodeRow = { rowCalls++; DownloadsCodec.encodeItem(it) },
        )
        var rows: List<DownloadItem> = List(20, ::item)
        repeat(5) { event ->
            val next = replace(rows, event) { it.copy(downloadedBytes = event + 10L) }
            projection.persistReplacement(ownerA, rows, next, isCurrent = { true }) {
                assertEquals(DownloadsCodec.encodeItems(next), it)
            }
            rows = next
        }
        assertEquals(5, fullCalls)
        assertEquals(0, rowCalls)
        val field = DownloadPayloadProjection::class.java.getDeclaredField("scratch").apply { isAccessible = true }
        assertEquals(null, field.get(projection))
        val cached = DownloadPayloadProjection::class.java.getDeclaredField("cached").apply { isAccessible = true }
        assertEquals(null, cached.get(projection))
    }

    @Test
    fun exactProfileCleanupDoesNotEvictAnotherOwnerAndDropsDeletedOwnerState() {
        val encoder = Encoder()
        val field = DownloadPayloadProjection::class.java.getDeclaredField("scratch").apply { isAccessible = true }
        val cache = DownloadPayloadProjection::class.java.getDeclaredField("cached").apply { isAccessible = true }
        val before = List(4, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        encoder.save(ownerA, before, first)
        val second = replace(first, 1) { it.copy(downloadedBytes = 20L) }
        encoder.save(ownerA, first, second)
        val originalScratch = field.get(encoder.projection)
        encoder.projection.clearForOwner(ownerB)
        assertTrue(field.get(encoder.projection) === originalScratch)
        val third = replace(second, 2) { it.copy(downloadedBytes = 30L) }
        encoder.save(ownerA, second, third)
        assertEquals(1, encoder.fullCalls)
        encoder.projection.clearForOwner(ownerA)
        assertEquals(null, field.get(encoder.projection))
        assertEquals(null, cache.get(encoder.projection))
        val nextOwner = replace(third, 3) { it.copy(downloadedBytes = 40L) }
        encoder.save(ownerB, third, nextOwner)
        val nextOwner2 = replace(nextOwner, 0) { it.copy(downloadedBytes = 50L) }
        encoder.projection.clearForOwner(ownerA)
        encoder.save(ownerB, nextOwner, nextOwner2)
        assertEquals(2, encoder.fullCalls)
    }

    @Test
    fun exactOwnerCleanupFencesFirstInFlightPublicationBeforeAnySnapshotExists() {
        var fullCalls = 0
        val projection = DownloadPayloadProjection(
            encodeAll = { fullCalls++; DownloadsCodec.encodeItems(it) },
            encodeRow = DownloadsCodec::encodeItem,
            minRows = 0,
        )
        val before = List(4, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        projection.persistReplacement(ownerA, before, first, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(first), it)
            projection.clearForOwner(ownerA)
        }
        val second = replace(first, 1) { it.copy(downloadedBytes = 20L) }
        projection.persistReplacement(ownerA, first, second, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(second), it)
            projection.clearForOwner(ownerB)
        }
        val third = replace(second, 2) { it.copy(downloadedBytes = 30L) }
        projection.persistReplacement(ownerA, second, third, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(third), it)
        }
        assertEquals(2, fullCalls)
        projection.clear()
        val cache = DownloadPayloadProjection::class.java.getDeclaredField("cached").apply { isAccessible = true }
        assertEquals(null, cache.get(projection))
    }

    @Test
    fun staleSnapshotCannotRetainCacheBeforeOrAfterPersistence() {
        var fullCalls = 0
        var rowCalls = 0
        val projection = DownloadPayloadProjection(
            encodeAll = { fullCalls++; DownloadsCodec.encodeItems(it) },
            encodeRow = { rowCalls++; DownloadsCodec.encodeItem(it) },
            minRows = 0,
        )
        val cached = DownloadPayloadProjection::class.java.getDeclaredField("cached").apply { isAccessible = true }
        val scratch = DownloadPayloadProjection::class.java.getDeclaredField("scratch").apply { isAccessible = true }
        val before = List(4, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        projection.persistReplacement(ownerA, before, first, isCurrent = { false }) {
            assertEquals(DownloadsCodec.encodeItems(first), it)
        }
        assertEquals(null, cached.get(projection))
        assertEquals(null, scratch.get(projection))
        var admitted = true
        val second = replace(first, 1) { it.copy(downloadedBytes = 20L) }
        projection.persistReplacement(ownerA, first, second, isCurrent = { admitted }) {
            assertEquals(DownloadsCodec.encodeItems(second), it)
            admitted = false
        }
        assertEquals(null, cached.get(projection))
        assertEquals(null, scratch.get(projection))
        val third = replace(second, 2) { it.copy(downloadedBytes = 30L) }
        projection.persistReplacement(ownerB, second, third, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(third), it)
        }
        val stale = replace(before, 3) { it.copy(downloadedBytes = 40L) }
        projection.persistReplacement(ownerA, before, stale, isCurrent = { false }) {
            assertEquals(DownloadsCodec.encodeItems(stale), it)
        }
        val next = replace(third, 0) { it.copy(downloadedBytes = 50L) }
        projection.persistReplacement(ownerB, third, next, isCurrent = { true }) {
            assertEquals(DownloadsCodec.encodeItems(next), it)
        }
        assertEquals(4, fullCalls)
        assertEquals(1, rowCalls)
    }

    @Test
    fun retiredGenerationCannotReadmitCacheWithUnchangedOwnerAndRows() {
        var currentGeneration = 1L
        var fullCalls = 0
        var rowCalls = 0
        val projection = DownloadPayloadProjection(
            encodeAll = { fullCalls++; DownloadsCodec.encodeItems(it) },
            encodeRow = { rowCalls++; DownloadsCodec.encodeItem(it) },
            minRows = 0,
        )
        val cached = DownloadPayloadProjection::class.java.getDeclaredField("cached").apply { isAccessible = true }
        val scratch = DownloadPayloadProjection::class.java.getDeclaredField("scratch").apply { isAccessible = true }
        val before = List(4, ::item)
        val first = replace(before, 0) { it.copy(downloadedBytes = 10L) }
        projection.persistReplacement(ownerA, before, first, isCurrent = { currentGeneration == 1L }) {
            assertEquals(DownloadsCodec.encodeItems(first), it)
            projection.clearForOwner(ownerA)
            currentGeneration = 2L
        }
        assertEquals(null, cached.get(projection))
        assertEquals(null, scratch.get(projection))
        val newGeneration = replace(before, 0) { it.copy(downloadedBytes = 20L) }
        projection.persistReplacement(ownerA, before, newGeneration, isCurrent = { currentGeneration == 2L }) {
            assertEquals(DownloadsCodec.encodeItems(newGeneration), it)
        }
        // A delayed callback from generation 1 has the same owner but no operation authority.
        projection.persistReplacement(ownerA, before, first, isCurrent = { currentGeneration == 1L }) {
            assertEquals(DownloadsCodec.encodeItems(first), it)
        }
        val next = replace(newGeneration, 1) { it.copy(downloadedBytes = 30L) }
        projection.persistReplacement(ownerA, newGeneration, next, isCurrent = { currentGeneration == 2L }) {
            assertEquals(DownloadsCodec.encodeItems(next), it)
        }
        assertEquals(3, fullCalls)
        assertEquals(1, rowCalls)
    }
}
