package com.nuvio.app.features.downloads

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttp
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidDownloadTransferTest {
    @get:Rule val temporary = TemporaryFolder()
    private val resumeKey = DownloadResumeKey.generate()

    /** Exact synthetic prior direct request, including the real bridge defaults. */
    private fun directProof(server: MockWebServer): String {
        val url = server.url("/video")
        val host = if (':' in url.host) "[${url.host}]" else url.host
        return resumeKey.fingerprint(
            Request.Builder().url(url)
                .header("Authorization", "Bearer test")
                .header("Host", "$host:${url.port}")
                .header("User-Agent", "okhttp/${OkHttp.VERSION}")
                .header("Accept-Encoding", "identity")
                .header("Connection", "Keep-Alive")
                .build(),
        )
    }

    @Test
    fun rejectsPartialResponseWhenNoRangeWasRequested(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-6/7")
                    .setHeader("ETag", "\"version-1\"")
                    .setBody("partial"),
            )
            val partial = File(temporary.newFolder(), "video.mkv.part")
            var headersObserved = false

            assertFailsWith<InvalidDownloadRangeException> {
                transferAndroidDownload(
                    downloadItem(server.url("/video").toString()).copy(totalBytes = 7L),
                    FileDownloadSink(partial),
                    validator = null, resumeKey = resumeKey,
                    onHeaders = { _, _, _ -> headersObserved = true },
                    onProgress = { _, _ -> },
                )
            }

            val request = server.takeRequest()
            assertNull(request.getHeader("Range"))
            assertFalse(headersObserved)
            assertEquals(0L, partial.length())
        }
    }

    @Test
    fun resumesPartialFileWithRangeAndValidator(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-10/11")
                .setHeader("ETag", "\"version-1\"").setBody(" world"))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("hello") }

            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server), onHeaders = { _, _, _ -> }, onProgress = { _, _ -> })

            assertEquals("hello world", partial.readText())
            val request = server.takeRequest()
            assertEquals("bytes=5-", request.getHeader("Range"))
            assertEquals("\"version-1\"", request.getHeader("If-Range"))
            assertEquals("identity", request.getHeader("Accept-Encoding"))
            assertEquals("Bearer test", request.getHeader("Authorization"))
        }
    }

    @Test
    fun changedStrongEtagOnPartialResponseRestartsBeforeAppending(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 5-10/11")
                    .setHeader("ETag", "\"version-2\"")
                    .setBody(" WORLD"),
            )
            server.enqueue(
                MockResponse()
                    .setHeader("ETag", "\"version-2\"")
                    .setBody("HELLO WORLD"),
            )
            val partial = File(temporary.newFolder(), "video.mkv.part").apply { writeText("hello") }
            val observedHeaders = mutableListOf<Pair<Long?, String?>>()
            val observedProgress = mutableListOf<Pair<Long, Long?>>()

            transferAndroidDownload(
                downloadItem(server.url("/video").toString()).copy(totalBytes = 11L),
                FileDownloadSink(partial),
                "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server),
                onHeaders = { total, etag, _ -> observedHeaders += total to etag },
                onProgress = { bytes, total -> observedProgress += bytes to total },
            )

            assertEquals("HELLO WORLD", partial.readText())
            assertEquals(listOf<Pair<Long?, String?>>(11L to "\"version-2\""), observedHeaders)
            assertTrue(observedProgress.any { it.first == 0L && it.second == null })

            val rejectedPartialRequest = server.takeRequest()
            assertEquals("bytes=5-", rejectedPartialRequest.getHeader("Range"))
            assertEquals("\"version-1\"", rejectedPartialRequest.getHeader("If-Range"))

            val cleanRestartRequest = server.takeRequest()
            assertNull(cleanRestartRequest.getHeader("Range"))
            assertNull(cleanRestartRequest.getHeader("If-Range"))
        }
    }

    @Test
    fun changedCompleteLengthOnPartialResponseRestartsBeforeAppending(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 5-9/10")
                    .setHeader("ETag", "\"version-1\"")
                    .setBody("WORLD"),
            )
            server.enqueue(
                MockResponse()
                    .setHeader("ETag", "\"version-1\"")
                    .setBody("HELLOWORLD"),
            )
            val partial = File(temporary.newFolder(), "video.mkv.part").apply { writeText("hello") }

            transferAndroidDownload(
                downloadItem(server.url("/video").toString()).copy(totalBytes = 11L),
                FileDownloadSink(partial),
                "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server),
                onHeaders = { _, _, _ -> },
                onProgress = { _, _ -> },
            )

            assertEquals("HELLOWORLD", partial.readText())
            assertEquals("bytes=5-", server.takeRequest().getHeader("Range"))
            val restart = server.takeRequest()
            assertNull(restart.getHeader("Range"))
            assertNull(restart.getHeader("If-Range"))
        }
    }

    @Test
    fun missingResponseEtagRestartsBeforeAppending(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 5-10/11")
                    .setBody(" world"),
            )
            server.enqueue(
                MockResponse()
                    .setHeader("ETag", "\"version-1\"")
                    .setBody("HELLO WORLD"),
            )
            val partial = File(temporary.newFolder(), "video.mkv.part").apply { writeText("hello") }

            transferAndroidDownload(
                downloadItem(server.url("/video").toString()).copy(totalBytes = 11L),
                FileDownloadSink(partial),
                "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server),
                onHeaders = { _, _, _ -> },
                onProgress = { _, _ -> },
            )

            assertEquals("HELLO WORLD", partial.readText())
            assertEquals(2, server.requestCount)
            val rejectedPartialRequest = server.takeRequest()
            assertEquals("bytes=5-", rejectedPartialRequest.getHeader("Range"))
            assertEquals("\"version-1\"", rejectedPartialRequest.getHeader("If-Range"))
            val cleanRestartRequest = server.takeRequest()
            assertNull(cleanRestartRequest.getHeader("Range"))
            assertNull(cleanRestartRequest.getHeader("If-Range"))
        }
    }

    @Test
    fun failedRestartTruncationNeverOpensThePartialSinkForAppend(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 5-10/11")
                    .setHeader("ETag", "\"version-2\"")
                    .setBody(" WORLD"),
            )
            val sink = object : DownloadSink {
                override fun length(): Long = 5L

                override fun open(append: Boolean): FileOutputStream =
                    throw AssertionError("The downloader must not open a mismatched partial response")

                override fun truncate(length: Long) {
                    throw IOException("Unable to clear the old partial file")
                }
            }

            assertFailsWith<InvalidDownloadRangeException> {
                transferAndroidDownload(
                    downloadItem(server.url("/video").toString()).copy(totalBytes = 11L),
                    sink,
                    "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server),
                    onHeaders = { _, _, _ -> },
                    onProgress = { _, _ -> },
                )
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun resumedResponseCompatibilityRequiresAnExactSingleEtagAndStableKnownLength() {
        assertTrue(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("\"version-1\""),
                savedTotalBytes = 11L,
                responseTotalBytes = 11L,
            ),
        )
        assertFalse(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("\"version-2\""),
                savedTotalBytes = 11L,
                responseTotalBytes = 11L,
            ),
        )
        assertFalse(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("\"version-1\"", "\"version-1\""),
                savedTotalBytes = 11L,
                responseTotalBytes = 11L,
            ),
        )
        assertFalse(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("W/\"version-1\""),
                savedTotalBytes = 11L,
                responseTotalBytes = 11L,
            ),
        )
        assertFalse(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("\"version-1\""),
                savedTotalBytes = 11L,
                responseTotalBytes = 10L,
            ),
        )
        assertFalse(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = emptyList(),
                savedTotalBytes = 11L,
                responseTotalBytes = 11L,
            ),
        )
        assertTrue(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("\"version-1\""),
                savedTotalBytes = null,
                responseTotalBytes = 10L,
            ),
        )
        assertTrue(
            isCompatibleResumedDownloadResponse(
                savedStrongEtag = "\"version-1\"",
                responseEtags = listOf("\"version-1\""),
                savedTotalBytes = 11L,
                responseTotalBytes = null,
            ),
        )
    }

    @Test
    fun ignoredRangeRestartsInsteadOfAppending(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("new file"))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("old prefix") }
            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                null, resumeKey = resumeKey, onHeaders = { _, _, _ -> }, onProgress = { _, _ -> })
            assertEquals("new file", partial.readText())
        }
    }

    @Test
    fun unsatisfiedRangeRetriesFromZero(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(416))
            server.enqueue(MockResponse().setBody("replacement"))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("old prefix") }
            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server), onHeaders = { _, _, _ -> }, onProgress = { _, _ -> })
            assertEquals("replacement", partial.readText())
            assertEquals("bytes=10-", server.takeRequest().getHeader("Range"))
            assertNull(server.takeRequest().getHeader("Range"))
        }
    }

    @Test
    fun fullReplacementClearsOldBytesBeforePersistingItsValidator(): Unit = runBlocking {
        for (retryAfterUnsatisfiedRange in listOf(false, true)) {
            MockWebServer().use { server ->
                if (retryAfterUnsatisfiedRange) server.enqueue(MockResponse().setResponseCode(416))
                server.enqueue(MockResponse().setHeader("ETag", "\"version-2\"").setBody("new file"))
                val partial = File(temporary.newFolder(), "video.mkv.part").apply { writeText("old prefix") }
                var headerCount = 0

                transferAndroidDownload(
                    downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                    "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server),
                    onHeaders = { total, validator, _ ->
                        assertEquals(0L, partial.length(), "Old bytes must be durably cleared before metadata changes")
                        assertEquals("\"version-2\"", validator)
                        assertEquals(8L, total)
                        headerCount++
                    },
                    onProgress = { _, _ -> },
                )

                assertEquals(1, headerCount)
                assertEquals("new file", partial.readText())
            }
        }
    }

    @Test
    fun fullReplacementDoesNotPublishHeadersWhenClearingPartialFails(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("ETag", "\"version-2\"").setBody("new file"))
            val partial = File(temporary.newFolder(), "video.mkv.part").apply { writeText("old prefix") }
            val delegate = FileDownloadSink(partial)
            val sink = object : DownloadSink by delegate {
                override fun truncate(length: Long) {
                    throw IOException("Unable to clear old bytes")
                }
            }
            var headersObserved = false

            assertFailsWith<IOException> {
                transferAndroidDownload(
                    downloadItem(server.url("/video").toString()), sink, "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server),
                    onHeaders = { _, _, _ -> headersObserved = true },
                    onProgress = { _, _ -> },
                )
            }

            assertFalse(headersObserved)
            assertEquals("old prefix", partial.readText())
        }
    }

    @Test
    fun mismatchedRangeDoesNotCorruptThePartialFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206).setHeader("ETag", "\"version-1\"")
                    .setHeader("Content-Range", "bytes 2-4/5").setBody("bad"))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("hello") }
            assertFailsWith<IOException> {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                    "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server), onHeaders = { _, _, _ -> }, onProgress = { _, _ -> })
            }
            assertEquals("hello", partial.readText())
        }
    }

    @Test
    fun chunkedPartialResponseWithWrongRangeLengthIsRolledBack(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("ETag", "\"version-1\"")
                    .setHeader("Content-Range", "bytes 5-6/11")
                    .setChunkedBody(" world", 2),
            )
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("hello") }

            assertFailsWith<IOException> {
                transferAndroidDownload(
                    downloadItem(server.url("/video").toString()),
                    FileDownloadSink(partial),
                    "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server), onHeaders = { _, _, _ -> }, onProgress = { _, _ -> },
                )
            }

            assertEquals("hello", partial.readText())
        }
    }

    @Test
    fun contentLengthMustMatchTheInclusiveContentRange(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("ETag", "\"version-1\"")
                    .setHeader("Content-Range", "bytes 5-6/11")
                    .setBody(" world"),
            )
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("hello") }

            assertFailsWith<IOException> {
                transferAndroidDownload(
                    downloadItem(server.url("/video").toString()),
                    FileDownloadSink(partial),
                    "\"version-1\"", resumeKey = resumeKey, validatorFingerprint = directProof(server), onHeaders = { _, _, _ -> }, onProgress = { _, _ -> },
                )
            }

            assertEquals("hello", partial.readText())
        }
    }

    @Test
    fun truncatedResponseNeverBecomesCompletedFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdefghij").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part")
            assertFailsWith<IOException> {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                    null, resumeKey = resumeKey, onHeaders = { _, _, _ -> }, onProgress = { _, _ -> })
            }
            assertFalse(File(directory, "video.mkv").exists())
            assertTrue(partial.length() < 10)
        }
    }

    @Test
    fun cancellationClosesBlockedSocketPromptlyAndKeepsPartialBytes(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdefghij").throttleBody(1, 10, TimeUnit.SECONDS))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part")
            val task = async(Dispatchers.Default) {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                    null, resumeKey = resumeKey, onHeaders = { _, _, _ -> }, onProgress = { _, _ -> })
            }
            withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) }
            withTimeout(5_000) {
                while (partial.length() == 0L) delay(10)
            }
            withTimeout(2_000) { task.cancelAndJoin() }
            assertEquals(1L, partial.length())
            assertFalse(File(directory, "video.mkv").exists())
        }
    }

    @Test
    fun retryPolicyDistinguishesTransientAndPermanentFailures() {
        assertTrue(shouldRetryAndroidDownload(IOException("connection lost"), 0))
        assertTrue(shouldRetryAndroidDownload(DownloadHttpException(503), 0))
        assertTrue(shouldRetryAndroidDownload(DownloadHttpException(429), 0))
        assertFalse(shouldRetryAndroidDownload(DownloadHttpException(403), 0))
        assertFalse(shouldRetryAndroidDownload(InvalidDownloadRangeException("invalid Content-Range"), 0))
        assertFalse(shouldRetryAndroidDownload(IOException("connection lost"), 4))
    }

    @Test
    fun retryPolicyCoversHttpStatusBoundariesAndRetryLimit() {
        val retryable = listOf(408, 429, 500, 599)
        val permanent = listOf(400, 401, 403, 404, 499, 600)

        retryable.forEach { status ->
            assertTrue(
                shouldRetryAndroidDownload(DownloadHttpException(status), 0),
                "HTTP $status should be retried",
            )
        }
        permanent.forEach { status ->
            assertFalse(
                shouldRetryAndroidDownload(DownloadHttpException(status), 0),
                "HTTP $status must not be retried",
            )
        }

        assertTrue(shouldRetryAndroidDownload(IOException("connection lost"), 3))
        assertFalse(shouldRetryAndroidDownload(IOException("connection lost"), 4))
        assertFalse(shouldRetryAndroidDownload(InvalidDownloadRangeException("invalid range"), 0))
    }
}

internal fun downloadItem(url: String = "https://example.com/video.mkv", id: String = "test-download") = DownloadItem(
    id = id,
    contentType = "movie",
    parentMetaId = "test-movie",
    parentMetaType = "movie",
    videoId = "test-movie",
    title = "Download test",
    streamTitle = "Test video",
    providerName = "Test",
    sourceUrl = url,
    sourceHeaders = mapOf("Authorization" to "Bearer test"),
    fileName = "video.mkv",
    status = DownloadStatus.Downloading,
    createdAtEpochMs = 1L,
    updatedAtEpochMs = 1L,
)
