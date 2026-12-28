package com.nuvio.app.features.debrid

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Immutable credential and owner lease. The key contains only opaque ownership identities. */
internal class DebridResolverGrant<C : Any>(
    val key: Any,
    val credential: C,
    private val ownerChanges: Flow<Unit>,
    private val fence: (() -> Unit) -> Boolean,
) {
    fun isCurrent(): Boolean = fence {}

    fun <T> readIfCurrent(action: () -> T): T? {
        var result: T? = null
        return if (fence { result = action() }) result else null
    }

    /** Cancel provider work only on actual lease revocation; caller cancellation still propagates. */
    suspend fun <T : Any> runWhileCurrent(operation: suspend (C) -> T): T? = coroutineScope {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return@coroutineScope null
        val worker = async(start = CoroutineStart.LAZY) {
            if (!isCurrent()) return@async null
            val result = operation(credential)
            currentCoroutineContext().ensureActive()
            readIfCurrent { result }
        }
        val revocation = launch(start = CoroutineStart.UNDISPATCHED) {
            if (isCurrent()) ownerChanges.first { !isCurrent() }
            worker.cancel()
        }
        worker.start()
        try {
            worker.await()?.let { result -> readIfCurrent { result } }
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (!isCurrent()) null else throw cancelled
        } finally {
            revocation.cancel()
        }
    }

    override fun toString(): String = "DebridResolverGrant"
}
