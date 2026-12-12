package com.nuvio.app.features.player

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class SubtitleFileCacheLimitTest {
    @Test
    fun unknownAndWithinLimitContentLengthsAreAllowed() {
        assertTrue(SubtitleFileCache.isSubtitleContentLengthAllowed(-1L, maxBytes = 10L))
        assertTrue(SubtitleFileCache.isSubtitleContentLengthAllowed(0L, maxBytes = 10L))
        assertTrue(SubtitleFileCache.isSubtitleContentLengthAllowed(10L, maxBytes = 10L))
        assertTrue(SubtitleFileCache.isSubtitleContentLengthAllowed(9L, maxBytes = 10L))
    }

    @Test
    fun contentLengthAboveLimitIsRejectedBeforeDownload() {
        assertFalse(SubtitleFileCache.isSubtitleContentLengthAllowed(11L, maxBytes = 10L))
    }

    @Test
    fun streamExactlyAtLimitIsCopiedCompletely() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val output = ByteArrayOutputStream()
        val copied = SubtitleFileCache.copySubtitleStream(
            input = ByteArrayInputStream(bytes),
            output = output,
            maxBytes = bytes.size.toLong(),
        )
        assertEquals(bytes.size.toLong(), copied)
        assertTrue(bytes.contentEquals(output.toByteArray()))
    }

    @Test
    fun streamOverLimitFailsWithoutWritingPastTheLimit() {
        val output = ByteArrayOutputStream()
        assertFailsWith<IOException> {
            SubtitleFileCache.copySubtitleStream(
                input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5)),
                output = output,
                maxBytes = 4L,
            )
        }
        assertTrue(output.size() <= 4)
    }

    @Test
    fun emptySubtitleStreamCopiesZeroBytes() {
        val output = ByteArrayOutputStream()
        assertEquals(
            0L,
            SubtitleFileCache.copySubtitleStream(
                input = ByteArrayInputStream(byteArrayOf()),
                output = output,
                maxBytes = 4L,
            ),
        )
        assertEquals(0, output.size())
    }

    @Test
    fun differentSourcesWithTheSameDisplayNameGetDifferentCacheFiles() {
        val first = SubtitleFileCache.subtitleCacheFileName(
            language = "English", name = "English", sourceUrl = "https://one.example/subtitle.srt", extension = "srt",
        )
        val second = SubtitleFileCache.subtitleCacheFileName(
            language = "English", name = "English", sourceUrl = "https://two.example/subtitle.srt", extension = "srt",
        )

        assertNotEquals(first, second)
        assertTrue(first.endsWith(".srt"))
        assertTrue(second.endsWith(".srt"))
        assertTrue(first.length <= 100)
    }

    @Test
    fun subtitleCacheRethrowsCancellationInsteadOfSkippingTheTrack() = runBlocking {
        val cancellation = CancellationException("caller cancelled")
        var failureHandlerCalled = false

        val thrown = assertFailsWith<CancellationException> {
            SubtitleFileCache.cacheSubtitleOrSkip(
                onFailure = { failureHandlerCalled = true },
            ) {
                throw cancellation
            }
        }

        assertEquals(cancellation, thrown)
        assertFalse(failureHandlerCalled)
    }

    @Test
    fun subtitleCacheSkipsOrdinaryTrackFailures() = runBlocking {
        var failureHandlerCalled = false

        val result = SubtitleFileCache.cacheSubtitleOrSkip(
            onFailure = { failureHandlerCalled = true },
        ) {
            throw IOException("subtitle unavailable")
        }

        assertEquals(null, result)
        assertTrue(failureHandlerCalled)
    }

    @Test
    fun sameSourceHasStableCacheFileName() {
        val first = SubtitleFileCache.subtitleCacheFileName(
            language = "English", name = "English", sourceUrl = "https://one.example/subtitle.srt?token=one", extension = "srt",
        )
        val second = SubtitleFileCache.subtitleCacheFileName(
            language = "English", name = "English", sourceUrl = "https://one.example/subtitle.srt?token=one", extension = "srt",
        )
        assertEquals(first, second)
    }
    @Test
    fun cacheCleanupPreservesLocalSubtitleSourcesUntilTheyAreCopied() {
        val directory = java.nio.file.Files.createTempDirectory("subtitle-cache").toFile()
        try {
            val source = java.io.File(directory, "incoming.srt").apply { writeText("subtitle source") }
            val staleCacheEntry = java.io.File(directory, "old-cache.srt").apply { writeText("stale") }

            val filesToDelete = SubtitleFileCache.filesToDelete(
                cacheFiles = directory.listFiles()?.toList().orEmpty(),
                preservedFiles = setOf(source),
            )

            assertEquals(1, filesToDelete.size)
            assertEquals(staleCacheEntry.canonicalFile, filesToDelete.single().canonicalFile)
            assertTrue(source.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

}
