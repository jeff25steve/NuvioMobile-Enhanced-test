package com.nuvio.app.features.downloads

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.create
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
class LegacyDownloadDelegateTest {
    @Test
    fun responseBodyDoesNotHideUnsatisfiedRangeStatus() = runBlocking {
        val url = NSURL(string = "https://example.com/video.mp4")
        val session = NSURLSession.sharedSession
        val task = session.dataTaskWithURL(url)
        var progressCalls = 0
        val delegate = LegacyDownloadDelegate(
            attemptedRangeRequest = true,
            resumeFromBytes = 10,
            tempPath = "/dev/null",
            onProgress = { _, _ -> progressCalls++ },
        )
        val response = NSHTTPURLResponse(
            uRL = url,
            statusCode = 416,
            HTTPVersion = "HTTP/1.1",
            headerFields = mapOf("Content-Range" to "bytes */5"),
        )
        val bodyBytes = "Range not satisfiable".encodeToByteArray()
        val body = bodyBytes.usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = bodyBytes.size.toULong())
        }

        try {
            delegate.URLSession(session, task, response) {}
            delegate.URLSession(session, task, body)
            delegate.URLSession(session, task, didCompleteWithError = null)

            assertEquals(416, delegate.awaitCompletion().statusCode)
            assertEquals(0, progressCalls, "An HTTP 416 response body must not be appended to the partial download")
        } finally {
            task.cancel()
        }
    }
}
