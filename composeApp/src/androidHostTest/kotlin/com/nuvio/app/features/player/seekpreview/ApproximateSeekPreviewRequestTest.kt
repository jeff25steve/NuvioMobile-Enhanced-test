package com.nuvio.app.features.player.seekpreview

import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApproximateSeekPreviewRequestTest {
    @Test
    fun expiredReadbackCannotCompleteReplacementRequest() {
        val old = CompletableFuture<String>()
        val pending = AtomicReference<CompletableFuture<String>?>(old)
        val captured = pending.get()!!
        old.cancel(true)
        val next = CompletableFuture<String>()
        pending.set(next)

        assertFalse(completeSeekPreviewFrameIfCurrent(pending, captured, "old"))
        assertFalse(next.isDone)
        assertTrue(completeSeekPreviewFrameIfCurrent(pending, next, "new"))
        assertEquals("new", next.get())
    }

    @Test
    fun canceledOwnerDoesNotPublishResult() {
        val old = CompletableFuture<String>()
        val pending = AtomicReference<CompletableFuture<String>?>(old)
        old.cancel(true)

        assertFalse(completeSeekPreviewFrameIfCurrent(pending, old, "old"))
    }

    @Test
    fun expiredQueuedRequestCannotInstall() {
        val request = CompletableFuture<String>()
        val pending = AtomicReference<CompletableFuture<String>?>(null)
        request.cancel(true)

        assertFalse(installSeekPreviewFrameRequest(pending, request) { false })
        assertEquals(null, pending.get())
    }

    @Test
    fun releasedGrabberCannotInstall() {
        val request = CompletableFuture<String>()
        val pending = AtomicReference<CompletableFuture<String>?>(null)

        assertFalse(installSeekPreviewFrameRequest(pending, request) { true })
        assertEquals(null, pending.get())
    }

    @Test
    fun releaseDuringAdmissionClearsOnlyThisRequest() {
        val request = CompletableFuture<String>()
        val pending = AtomicReference<CompletableFuture<String>?>(null)
        var calls = 0

        assertFalse(installSeekPreviewFrameRequest(pending, request) { ++calls > 1 })
        assertEquals(null, pending.get())
    }

    @Test
    fun admissionDoesNotDisplaceAnExistingRequest() {
        val existing = CompletableFuture<String>()
        val newcomer = CompletableFuture<String>()
        val pending = AtomicReference<CompletableFuture<String>?>(existing)

        assertFalse(installSeekPreviewFrameRequest(pending, newcomer) { false })
        assertTrue(pending.get() === existing)
    }
}
