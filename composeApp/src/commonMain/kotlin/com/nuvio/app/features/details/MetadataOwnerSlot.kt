package com.nuvio.app.features.details

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Start collecting ownership only after a real consumer requests it. */
internal class MetadataOwnerObservation(
    scope: CoroutineScope,
    changes: () -> Flow<Unit>,
    refresh: () -> Unit,
) {
    // Creating the repository (including binding a peek function reference) must
    // not dispatch to Main or initialize account-dependent Flow sources.
    private val job by lazy {
        scope.launch(start = CoroutineStart.LAZY) { changes().collect { refresh() } }
    }

    fun start() {
        // The lazy delegate's synchronization has completed before dispatch.
        job.start()
    }
}

internal data class MetadataOwnerAvailability(val epoch: Long = 0L, val ready: Boolean = false)

/** An opaque, ready local owner. The fence is synchronous and never performs network work. */
internal class MetadataAccessOwner(
    internal val key: Any,
    private val fence: (() -> Unit) -> Boolean,
) {
    fun isCurrent(): Boolean = fence {}

    fun <T> readIfCurrent(action: () -> T): T? {
        var result: T? = null
        return if (fence { result = action() }) result else null
    }

    override fun toString(): String = "MetadataAccessOwner"
}

/**
 * The caller enters account then profile ownership before taking this lock.
 * Revocation takes a snapshot, releases this lock, and checks the account/profile
 * fence before conditionally clearing the old slot. Never acquire an owner fence
 * while holding the slot lock. Cancellation must happen after all locks release.
 */
internal class MetadataOwnerSlot {
    private val lock = SynchronizedObject()
    private var current: MetadataAccessOwner? = null

    fun admit(owner: MetadataAccessOwner, onChanged: (hadOwner: Boolean) -> Unit): Boolean =
        owner.readIfCurrent {
            synchronized(lock) {
                val previous = current
                if (previous?.key != owner.key) {
                    onChanged(previous != null)
                    current = owner
                }
                true
            }
        } == true

    fun <T> read(owner: MetadataAccessOwner, action: () -> T): T? =
        owner.readIfCurrent {
            synchronized(lock) {
                if (current?.key != owner.key) null else action()
            }
        }

    /** Reuse a still-current lease instead of capturing SDK/profile state again. */
    fun currentIfValid(): MetadataAccessOwner? {
        val owner = synchronized(lock) { current } ?: return null
        return read(owner) { owner }
    }

    /** Capture only the already-current owner matching an observed generation; never admit a replacement. */
    fun currentIfValidWhen(condition: () -> Boolean): MetadataAccessOwner? {
        val owner = currentIfValid() ?: return null
        return read(owner) { owner.takeIf { condition() } }
    }

    /**
     * Gate an existing local repository commit without holding the metadata
     * slot lock while entering that repository. The account/profile lease
     * remains held, so another owner cannot become ready between check and commit.
     */
    fun <T> readLease(owner: MetadataAccessOwner, check: () -> Boolean, action: () -> T): T? =
        owner.readIfCurrent {
            val admitted = synchronized(lock) { current?.key == owner.key && check() }
            if (admitted) action() else null
        }

    fun <T> readCurrent(action: () -> T): T? {
        val owner = synchronized(lock) { current } ?: return null
        return read(owner, action)
    }

    fun revokeIfStale(onRevoked: () -> Unit): Boolean {
        val observed = synchronized(lock) { current } ?: return false
        if (observed.isCurrent()) return false
        return synchronized(lock) {
            if (current !== observed) return@synchronized false
            current = null
            onRevoked()
            true
        }
    }

    fun <T> synchronizedState(action: () -> T): T = synchronized(lock) { action() }

    fun clear(onClear: () -> Unit) = synchronized(lock) {
        current = null
        onClear()
    }
}

/**
 * Revalidate on observer delivery outside the publisher's synchronous stack.
 * In particular, a slot-only reset can emit while its slot lock is held;
 * an unconfined collector must never acquire account/profile gates inline.
 */
internal fun <T> guardedMetadataFlow(
    source: StateFlow<T>,
    readCurrent: () -> T,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Flow<T> = source.map { readCurrent() }.distinctUntilChanged().flowOn(dispatcher)

/** A caller-supplied lease is an exact requirement, never a hint to capture a replacement. */
internal fun selectMetadataRequestOwner(
    requiredOwner: MetadataAccessOwner?,
    captureCurrent: () -> MetadataAccessOwner?,
    admitRequired: (MetadataAccessOwner) -> MetadataAccessOwner?,
): MetadataAccessOwner? = if (requiredOwner == null) captureCurrent() else admitRequired(requiredOwner)
