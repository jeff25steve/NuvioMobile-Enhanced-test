package com.nuvio.app.features.downloads

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AndroidDownloadResumeProvenanceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun legacyPartialFromAnActualEarlierRedirectCannotAppendToANewResourceWithTheSameValidator() = runBlocking {
        MockWebServer().use { server ->
            val useReplacement = AtomicBoolean(false)
            val key = DownloadResumeKey.generate()
            val previousValidator = AtomicReference<String?>()
            val previousTotal = AtomicReference<Long?>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/source" -> MockResponse().setResponseCode(302).setHeader(
                        "Location", server.url(if (useReplacement.get()) "/replacement" else "/original"),
                    )
                    "/original" -> MockResponse()
                        .setHeader("ETag", "\"shared\"")
                        .setBody("hello world")
                        .throttleBody(5, 10, TimeUnit.SECONDS)
                    "/replacement" -> if (request.getHeader("Range") == "bytes=5-") {
                        MockResponse().setResponseCode(206)
                            .setHeader("ETag", "\"shared\"")
                            .setHeader("Content-Range", "bytes 5-10/11")
                            .setBody(" WORLD")
                    } else {
                        MockResponse().setHeader("ETag", "\"shared\"").setBody("HELLO WORLD")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val partial = File(temporary.newFolder(), "video.mkv.part")
            val item = downloadItem(server.url("/source").toString())
            val earlier = async(Dispatchers.Default) {
                transferAndroidDownload(
                    item, FileDownloadSink(partial), validator = null, resumeKey = key,
                    onHeaders = { total, validator, _ -> previousTotal.set(total); previousValidator.set(validator) },
                    onProgress = { _, _ -> },
                )
            }
            try {
                withTimeout(5_000) {
                    while (partial.length() < 5L) delay(10)
                }
                withTimeout(2_000) { earlier.cancelAndJoin() }
            } finally { earlier.cancel() }
            assertEquals("hello", partial.readText())
            assertEquals(11L, previousTotal.get())
            assertEquals("\"shared\"", previousValidator.get())
            assertEquals("/source", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).path)
            assertEquals("/original", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).path)

            // This models the real legacy persisted record: only an ETag/length,
            // no proof of the final resource that produced the partial prefix.
            useReplacement.set(true)
            transferAndroidDownload(
                item.copy(totalBytes = previousTotal.get()), FileDownloadSink(partial),
                validator = previousValidator.get(), resumeKey = key,
                onHeaders = { _, _, _ -> }, onProgress = { _, _ -> },
            )
            assertEquals("HELLO WORLD", partial.readText(), "Never append unrelated representation bytes")
            val source = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            val replacement = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("/source", source.path)
            assertEquals("/replacement", replacement.path)
            assertNull(replacement.getHeader("If-Range"))
            assertNull(replacement.getHeader("Range"))
        }
    }

    @Test
    fun exactProvenRedirectTargetResumesWithoutSendingValidatorToTheInitialOrigin() = runBlocking {
        exerciseCrossOriginResume(changeTarget = false)
    }

    @Test
    fun changedProvenRedirectTargetNeverReceivesThePreviousValidator() = runBlocking {
        exerciseCrossOriginResume(changeTarget = true)
    }

    private suspend fun exerciseCrossOriginResume(changeTarget: Boolean) {
        MockWebServer().use { original ->
            MockWebServer().use { cdn ->
                val secondPhase = AtomicBoolean(false)
                val target = cdn.url("/media?fixture=a%2Bb")
                val replacement = cdn.url("/replacement?fixture=a%2Bb")
                original.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        MockResponse().setResponseCode(302).setHeader(
                            "Location", if (secondPhase.get() && changeTarget) replacement else target,
                        )
                }
                cdn.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        if (!secondPhase.get()) {
                            partialOriginal()
                        } else if (request.getHeader("Range") == "bytes=5-") {
                            MockResponse().setResponseCode(206)
                                .setHeader("ETag", "\"shared\"")
                                .setHeader("Content-Range", "bytes 5-10/11")
                                .setBody(if (changeTarget) " WORLD" else " world")
                        } else {
                            MockResponse().setHeader("ETag", "\"shared\"")
                                .setBody(if (changeTarget) "HELLO WORLD" else "hello world")
                        }
                }
                val key = DownloadResumeKey.generate()
                val item = downloadItem(original.url("/source").toString())
                val partial = File(temporary.newFolder(), "video.mkv.part")
                val prior = captureActualPartial(item, partial, key)
                assertNull(assertNotNull(original.takeRequest(5, TimeUnit.SECONDS)).getHeader("Range"))
                val firstCdn = assertNotNull(cdn.takeRequest(5, TimeUnit.SECONDS))
                assertNull(firstCdn.getHeader("Authorization"))
                assertEquals("/media?fixture=a%2Bb", firstCdn.path)
                secondPhase.set(true)
                var resultingFingerprint: String? = null
                transferAndroidDownload(
                    item.copy(totalBytes = prior.total), FileDownloadSink(partial),
                    validator = prior.validator, validatorFingerprint = prior.fingerprint, resumeKey = key,
                    onHeaders = { _, _, fingerprint -> resultingFingerprint = fingerprint },
                    onProgress = { _, _ -> },
                )
                assertEquals(if (changeTarget) "HELLO WORLD" else "hello world", partial.readText())
                val initial = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val final = assertNotNull(cdn.takeRequest(5, TimeUnit.SECONDS))
                assertNull(initial.getHeader("Range"))
                assertNull(initial.getHeader("If-Range"))
                assertEquals("Bearer test", initial.getHeader("Authorization"))
                assertNull(final.getHeader("Authorization"))
                if (changeTarget) {
                    assertEquals("/replacement?fixture=a%2Bb", final.path)
                    assertNull(final.getHeader("Range"))
                    assertNull(final.getHeader("If-Range"))
                    kotlin.test.assertNotEquals(prior.fingerprint, resultingFingerprint)
                } else {
                    assertEquals("/media?fixture=a%2Bb", final.path)
                    assertEquals("bytes=5-", final.getHeader("Range"))
                    assertEquals("\"shared\"", final.getHeader("If-Range"))
                    assertEquals(prior.fingerprint, resultingFingerprint)
                }
                assertNotNull(resultingFingerprint)
            }
        }
    }

    @Test
    fun sameTargetWithDifferentProviderAuthorizationCannotReuseOldRepresentation() = runBlocking {
        MockWebServer().use { server ->
            val secondPhase = AtomicBoolean(false)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (!secondPhase.get()) partialOriginal() else replacementResponse(request)
            }
            val key = DownloadResumeKey.generate()
            val item = downloadItem(server.url("/source").toString()).copy(
                sourceHeaders = mapOf("Authorization" to "fixture-first"),
            )
            val partial = File(temporary.newFolder(), "video.mkv.part")
            val prior = captureActualPartial(item, partial, key)
            assertEquals("fixture-first", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).getHeader("Authorization"))
            secondPhase.set(true)
            transferAndroidDownload(
                item.copy(totalBytes = prior.total, sourceHeaders = mapOf("Authorization" to "fixture-second")),
                FileDownloadSink(partial), validator = prior.validator,
                validatorFingerprint = prior.fingerprint, resumeKey = key,
                onHeaders = { _, _, _ -> }, onProgress = { _, _ -> },
            )
            assertEquals("HELLO WORLD", partial.readText())
            val current = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("fixture-second", current.getHeader("Authorization"))
            assertNull(current.getHeader("Range"))
            assertNull(current.getHeader("If-Range"))
        }
    }

    @Test
    fun returnToSameWireUrlAfterCrossingOriginDoesNotReusePriorAuthenticatedRepresentation() = runBlocking {
        MockWebServer().use { original ->
            MockWebServer().use { foreign ->
                val calls = AtomicInteger()
                original.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse = when (calls.incrementAndGet()) {
                        1 -> partialOriginal()
                        2 -> MockResponse().setResponseCode(302).setHeader("Location", foreign.url("/return"))
                        else -> replacementResponse(request)
                    }
                }
                foreign.enqueue(MockResponse().setResponseCode(302).setHeader("Location", original.url("/source")))
                val key = DownloadResumeKey.generate()
                val item = downloadItem(original.url("/source").toString())
                val partial = File(temporary.newFolder(), "video.mkv.part")
                val prior = captureActualPartial(item, partial, key)
                assertEquals("Bearer test", assertNotNull(original.takeRequest(5, TimeUnit.SECONDS)).getHeader("Authorization"))
                transferAndroidDownload(
                    item.copy(totalBytes = prior.total), FileDownloadSink(partial),
                    validator = prior.validator, validatorFingerprint = prior.fingerprint, resumeKey = key,
                    onHeaders = { _, _, _ -> }, onProgress = { _, _ -> },
                )
                assertEquals("HELLO WORLD", partial.readText())
                val admitted = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val other = assertNotNull(foreign.takeRequest(5, TimeUnit.SECONDS))
                val returned = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                // The initial request still matches the exact previous authenticated resource.
                assertEquals("bytes=5-", admitted.getHeader("Range"))
                assertEquals("\"shared\"", admitted.getHeader("If-Range"))
                assertEquals("Bearer test", admitted.getHeader("Authorization"))
                for (request in listOf(other, returned)) {
                    assertNull(request.getHeader("Authorization"))
                    assertNull(request.getHeader("Range"))
                    assertNull(request.getHeader("If-Range"))
                }
            }
        }
    }

    @Test
    fun unknownLegacyProofDoesNotDiscardPartialBeforeASuccessfulReplacement() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            val key = DownloadResumeKey.generate()
            val partial = File(temporary.newFolder(), "video.mkv.part").apply { writeText("hello") }
            kotlin.test.assertFailsWith<DownloadHttpException> {
                transferAndroidDownload(
                    downloadItem(server.url("/source").toString()).copy(totalBytes = 11L),
                    FileDownloadSink(partial), validator = "\"shared\"", resumeKey = key,
                    onHeaders = { _, _, _ -> error("Failed response must not change proof") },
                    onProgress = { _, _ -> },
                )
            }
            assertEquals("hello", partial.readText())
            val request = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertNull(request.getHeader("Range"))
            assertNull(request.getHeader("If-Range"))
        }
    }

    @Test
    fun unmatchedCurrentContextCannotAppendAnUnsolicitedPartialResponse() = runBlocking {
        MockWebServer().use { server ->
            val secondPhase = AtomicBoolean(false)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (!secondPhase.get()) partialOriginal() else MockResponse().setResponseCode(206)
                        .setHeader("ETag", "\"shared\"")
                        .setHeader("Content-Range", "bytes 5-10/11")
                        .setBody(" WORLD")
            }
            val key = DownloadResumeKey.generate()
            val item = downloadItem(server.url("/source").toString())
            val partial = File(temporary.newFolder(), "video.mkv.part")
            val prior = captureActualPartial(item, partial, key)
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            secondPhase.set(true)
            kotlin.test.assertFailsWith<InvalidDownloadRangeException> {
                transferAndroidDownload(
                    item.copy(totalBytes = prior.total, sourceHeaders = mapOf("Authorization" to "fixture-new")),
                    FileDownloadSink(partial), validator = prior.validator, resumeKey = key,
                    validatorFingerprint = prior.fingerprint,
                    onHeaders = { _, _, _ -> error("Unadmitted partial must not change proof") },
                    onProgress = { _, _ -> },
                )
            }
            assertEquals("hello", partial.readText())
            val request = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertNull(request.getHeader("Range"))
            assertNull(request.getHeader("If-Range"))
        }
    }

    private data class Prior(val total: Long, val validator: String, val fingerprint: String)

    private suspend fun captureActualPartial(item: DownloadItem, partial: File, key: DownloadResumeKey): Prior =
        coroutineScope {
            val proof = AtomicReference<Prior?>()
            val task = async(Dispatchers.Default) {
                transferAndroidDownload(
                    item, FileDownloadSink(partial), validator = null, resumeKey = key,
                    onHeaders = { total, validator, fingerprint ->
                        proof.set(Prior(assertNotNull(total), assertNotNull(validator), assertNotNull(fingerprint)))
                    },
                    onProgress = { _, _ -> },
                )
            }
            try {
                withTimeout(5_000) { while (partial.length() < 5L) delay(10) }
                withTimeout(2_000) { task.cancelAndJoin() }
            } finally { task.cancel() }
            assertEquals("hello", partial.readText())
            assertNotNull(proof.get())
        }

    private fun partialOriginal(): MockResponse = MockResponse()
        .setHeader("ETag", "\"shared\"")
        .setBody("hello world")
        .throttleBody(5, 10, TimeUnit.SECONDS)

    private fun replacementResponse(request: RecordedRequest): MockResponse =
        if (request.getHeader("Range") == "bytes=5-") {
            MockResponse().setResponseCode(206).setHeader("ETag", "\"shared\"")
                .setHeader("Content-Range", "bytes 5-10/11").setBody(" WORLD")
        } else MockResponse().setHeader("ETag", "\"shared\"").setBody("HELLO WORLD")

}
