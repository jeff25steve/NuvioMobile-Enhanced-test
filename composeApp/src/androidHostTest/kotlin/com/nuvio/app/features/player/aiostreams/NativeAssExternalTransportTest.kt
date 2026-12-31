package com.nuvio.app.features.player.aiostreams

import com.nuvio.app.features.player.RemoteSubtitleReadException
import com.nuvio.app.features.player.RemoteSubtitleFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeAssExternalTransportTest {
    @Test
    fun actualSecureTransportPreservesScriptAndSameOriginHeaders() = runBlocking {
        MockWebServer().use { server ->
            val script = "[Script Info]\nTitle: Fixture\n"
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/ass")))
            server.enqueue(MockResponse().setBody("\uFEFF  \n$script"))
            val gate = NativeAssExternalGeneration()
            val ticket = gate.begin()
            val owner = AtomicBoolean(true)
            val admit = { gate.isCurrent(ticket) && owner.get() }
            val result = prepareNativeExternalAssScript(
                server.url("/entry").toString(),
                mapOf("Authorization" to "fixture-token"),
                admit,
            )
            assertContentEquals(script.toByteArray(Charsets.UTF_8), assertNotNull(result))
            assertEquals("fixture-token", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).getHeader("Authorization"))
            assertEquals("fixture-token", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).getHeader("Authorization"))
        }
    }

    @Test
    fun revokedNativeAssOwnerCannotSendASecondSameOriginExchange() = runBlocking {
        MockWebServer().use { server ->
            val owner = AtomicBoolean(true)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/entry") {
                        owner.set(false)
                        MockResponse().setResponseCode(302).setHeader("Location", server.url("/follow"))
                    } else MockResponse().setBody("[Script Info]")
            }
            val gate = NativeAssExternalGeneration()
            val ticket = gate.begin()
            val error = assertFailsWith<RemoteSubtitleReadException> {
                prepareNativeExternalAssScript(
                    server.url("/entry").toString(), mapOf("X-Api-Key" to "fixture-key"),
                    admit = { gate.isCurrent(ticket) && owner.get() },
                )
            }
            assertEquals(RemoteSubtitleFailure.OWNER_CHANGED, error.reason)
            assertEquals("fixture-key", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).getHeader("X-Api-Key"))
            assertNull(server.takeRequest(500, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun selectionReplacementAndClearPermanentlyRetireOldWorkerTickets() {
        val gate = NativeAssExternalGeneration()
        val first = gate.begin()
        assertTrue(gate.isCurrent(first))
        val second = gate.begin()
        assertFalse(gate.isCurrent(first))
        assertTrue(gate.isCurrent(second))
        gate.invalidate()
        assertFalse(gate.isCurrent(second))
        val third = gate.begin()
        assertFalse(gate.isCurrent(first))
        assertFalse(gate.isCurrent(second))
        assertTrue(gate.isCurrent(third))
    }

    @Test
    fun actualWorkerAdmissionAllowsNormalJobCompletionButNeverCancellationOrOwnerRevocation() = runBlocking {
        val gate = NativeAssExternalGeneration()
        val owner = AtomicBoolean(true)
        val completed = Job()
        val first = gate.begin()
        val firstAdmission = gate.admission(first, completed, owner::get)
        completed.complete()
        // The worker can parse after the enqueue coroutine completed normally.
        assertTrue(withContext(Dispatchers.Default) { firstAdmission() })
        owner.set(false)
        assertFalse(withContext(Dispatchers.Default) { firstAdmission() })

        owner.set(true)
        val cancelled = Job()
        val second = gate.begin()
        val secondAdmission = gate.admission(second, cancelled, owner::get)
        assertFalse(withContext(Dispatchers.Default) { firstAdmission() })
        assertTrue(withContext(Dispatchers.Default) { secondAdmission() })
        cancelled.cancel()
        assertFalse(withContext(Dispatchers.Default) { secondAdmission() })
    }

    @Test
    fun nonCooperativeReturnedBodyCannotPrepareAnOldSelection() = runBlocking {
        val gate = NativeAssExternalGeneration()
        val ticket = gate.begin()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val task = async {
            prepareNativeExternalAssScript(
                "https://fixture.invalid/sub.ass", emptyMap(), { gate.isCurrent(ticket) },
                readText = { _, _, _ ->
                    entered.complete(Unit)
                    release.await()
                    "[Script Info]"
                },
            )
        }
        entered.await()
        gate.invalidate()
        release.complete(Unit)
        assertNull(task.await())
    }

    @Test
    fun invalidScriptAndAlreadyRetiredSelectionAreNotPrepared() = runBlocking {
        val gate = NativeAssExternalGeneration()
        val ticket = gate.begin()
        var calls = 0
        val readText: suspend (String, Map<String, String>, () -> Boolean) -> String = { _, _, _ ->
            calls++
            "not an ASS script"
        }
        assertNull(prepareNativeExternalAssScript("https://fixture.invalid/a", emptyMap(), { gate.isCurrent(ticket) }, readText))
        assertEquals(1, calls)
        gate.invalidate()
        assertNull(prepareNativeExternalAssScript("https://fixture.invalid/a", emptyMap(), { gate.isCurrent(ticket) }, readText))
        assertEquals(1, calls)
    }

    @Test
    fun cancellationIsNotConvertedIntoSuccessfulPreparedBytes(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val task = async {
            prepareNativeExternalAssScript("https://fixture.invalid/a", emptyMap(), { true }) { _, _, _ ->
                entered.complete(Unit)
                release.await()
                "[Script Info]"
            }
        }
        entered.await()
        task.cancelAndJoin()
        assertTrue(task.isCancelled)
        assertFailsWith<CancellationException> { task.await() }
    }
}
