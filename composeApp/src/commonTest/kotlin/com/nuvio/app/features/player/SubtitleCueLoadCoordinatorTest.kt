package com.nuvio.app.features.player

import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleCueLoadCoordinatorTest {
    @Test
    fun forcedRetryCannotBeOverwrittenByLateNonCooperativePreviousResult() = runTest {
        val owner = SubtitleCueLoadCoordinator()
        var identity = "A"
        var loading = false
        var result = ""
        lateinit var old: Continuation<String>
        lateinit var next: Continuation<String>
        fun start(load: suspend () -> String) = owner.start(
            backgroundScope, identity, { identity == "A" },
            { loading = true }, load,
            { result = it; loading = false }, { loading = false },
        )
        start { suspendCoroutine { old = it } }
        runCurrent()
        start { suspendCoroutine { next = it } }
        runCurrent()
        next.resume("new cue")
        runCurrent()
        old.resume("stale cue")
        runCurrent()

        assertEquals("new cue", result)
        assertFalse(loading)
        assertTrue(owner.hasResult("A"))
        assertFalse(owner.hasActive("A"))
    }

    @Test
    fun selectionAbaInvalidatesOriginalAttemptEvenWhenIdentityMatchesAgain() = runTest {
        val owner = SubtitleCueLoadCoordinator()
        var identity = "A"
        var result = ""
        lateinit var old: Continuation<String>
        owner.start(backgroundScope, identity, { identity == "A" }, {}, { suspendCoroutine { old = it } },
            { result = it }, {})
        runCurrent()
        owner.invalidate()
        identity = "B"
        owner.invalidate()
        identity = "A"
        old.resume("stale cue")
        runCurrent()
        assertEquals("", result)
        assertFalse(owner.hasResult("A"))

        owner.start(backgroundScope, identity, { identity == "A" }, {}, { "fresh cue" }, { result = it }, {})
        runCurrent()
        assertEquals("fresh cue", result)
        assertTrue(owner.hasResult("A"))
    }

    @Test
    fun staleCancellationAndFailureCannotClearReplacementLoading() = runTest {
        val owner = SubtitleCueLoadCoordinator()
        var loading = false
        var result = ""
        lateinit var old: Continuation<String>
        lateinit var next: Continuation<String>
        fun start(load: suspend () -> String) = owner.start(
            backgroundScope, "A", { true }, { loading = true },
            {
                try { load() } catch (error: IllegalStateException) { "error" }
            },
            { result = it; loading = false }, { loading = false },
        )
        start { suspendCoroutine { old = it } }
        runCurrent()
        start { suspendCoroutine { next = it } }
        runCurrent()
        old.resumeWithException(IllegalStateException("old provider failure"))
        runCurrent()
        assertTrue(loading)
        assertEquals("", result)
        next.resume("new cue")
        runCurrent()
        assertEquals("new cue", result)
        assertFalse(loading)
    }

    @Test
    fun cancellationPropagatesAndResetBeforeStartPreventsProviderAdmission() = runTest {
        val owner = SubtitleCueLoadCoordinator()
        var calls = 0
        var loading = false
        val detached = owner.start(backgroundScope, "A", { true }, { loading = true },
            { calls++; "old" }, { error("detached attempt published") }, {})
        owner.invalidate()
        runCurrent()
        assertTrue(detached.isCancelled)
        assertEquals(0, calls)
        val current = owner.start(backgroundScope, "A", { true }, { loading = true },
            { awaitCancellation() }, { _: String -> error("cancelled attempt published") }, { loading = false })
        runCurrent()
        current.cancelAndJoin()
        assertTrue(current.isCancelled)
        assertFalse(loading)
        assertFalse(owner.hasResult("A"))
    }

    @Test
    fun changedExactIdentityRejectsResultBeforePublication() = runTest {
        val owner = SubtitleCueLoadCoordinator()
        var current = "subtitle-A"
        var result = ""
        lateinit var response: Continuation<String>
        owner.start(backgroundScope, current, { current == "subtitle-A" }, {}, { suspendCoroutine { response = it } },
            { result = it }, {})
        runCurrent()
        current = "subtitle-A-new-url"
        response.resume("stale cue")
        runCurrent()
        assertEquals("", result)
        assertFalse(owner.hasResult("subtitle-A"))
    }
}
