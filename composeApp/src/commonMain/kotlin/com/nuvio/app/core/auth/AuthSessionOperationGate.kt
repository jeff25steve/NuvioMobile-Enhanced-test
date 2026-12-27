package com.nuvio.app.core.auth

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex

/**
 * Tracks in-flight operations that can import a Supabase session.
 *
 * A server switch blocks new operations, invalidates their ownership tokens, and returns
 * the jobs that must finish cancellation before the old client's stored session is cleared.
 */
internal class AuthSessionOperationGate {
    private val lock = SynchronizedObject()
    private val resetMutex = Mutex()
    private var nextOperationId = 0L
    private var pendingResets = 0
    private var resetRevision = 0L
    private val mutableResetRevisions = MutableStateFlow(0L)
    val resetRevisions = mutableResetRevisions.asStateFlow()
    private val operations = mutableMapOf<Long, Job>()
    private val mutableOperationRevisions = MutableStateFlow(0L)
    val operationRevisions = mutableOperationRevisions.asStateFlow()

    /** Local cached access additionally rejects pending or superseding session imports. */
    internal data class IdleLocalStamp(val resetRevision: Long, val operationRevision: Long)

    fun beginOperation(job: Job): Long? {
        val id = synchronized(lock) {
            if (pendingResets > 0) return@synchronized null
            (++nextOperationId).also { operations[it] = job }
        }
        id?.let { revision -> mutableOperationRevisions.update { maxOf(it, revision) } }
        return id
    }

    fun isCurrent(operation: Long): Boolean = synchronized(lock) {
        pendingResets == 0 && operation in operations
    }

    fun runIfOpen(block: () -> Unit): Boolean = synchronized(lock) {
        if (pendingResets > 0) return@synchronized false
        block()
        true
    }

    /** A local UI lease is revoked by any reserved reset, even one that later aborts. */
    fun <T> captureOpenResetRevision(block: (Long) -> T): T? = synchronized(lock) {
        if (pendingResets > 0) null else block(resetRevision)
    }

    fun runIfOpenAtResetRevision(expected: Long, block: () -> Unit): Boolean = synchronized(lock) {
        if (pendingResets > 0 || resetRevision != expected) return@synchronized false
        block()
        true
    }

    fun <T> captureIdleLocalStamp(block: (IdleLocalStamp) -> T): T? = synchronized(lock) {
        if (pendingResets > 0 || operations.isNotEmpty()) null
        else block(IdleLocalStamp(resetRevision, nextOperationId))
    }

    fun runIfIdleLocalStampCurrent(expected: IdleLocalStamp, block: () -> Unit): Boolean = synchronized(lock) {
        if (pendingResets > 0 || operations.isNotEmpty() ||
            expected.resetRevision != resetRevision || expected.operationRevision != nextOperationId
        ) return@synchronized false
        block()
        true
    }

    fun finishOperation(operation: Long) {
        synchronized(lock) {
            operations.remove(operation)
        }
    }

    /**
     * Acquires exclusive ownership of an account/session reset.
     *
     * The mutex serializes server switches, sign-outs and account deletion. The gate remains
     * closed while ownership is handed to another queued reset.
     */
    suspend fun beginReset(): List<Job> {
        // Register the reset request before suspending on the mutex. This reservation is
        // the source of truth for the operation gate; Mutex.isLocked is only a snapshot and
        // cannot safely reconstruct gate state across a concurrent unlock/lock handoff.
        val revision = synchronized(lock) {
            pendingResets += 1
            ++resetRevision
        }
        // Notify after releasing the gate lock, before waiting for exclusive reset ownership.
        mutableResetRevisions.update { maxOf(it, revision) }

        try {
            resetMutex.lock()
        } catch (error: Throwable) {
            synchronized(lock) {
                pendingResets -= 1
            }
            throw error
        }

        return try {
            synchronized(lock) {
                operations.values.distinct()
            }
        } catch (error: Throwable) {
            resetMutex.unlock()
            synchronized(lock) {
                pendingResets -= 1
            }
            throw error
        }
    }

    fun endReset() {
        resetMutex.unlock()
        synchronized(lock) {
            pendingResets -= 1
        }
    }
}
