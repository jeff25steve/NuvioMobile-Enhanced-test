package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Coalesces reentrant queue wakeups without holding a lock across platform callbacks. */
internal class DownloadQueueDrainGate {
    private val lock = SynchronizedObject()
    private var draining = false
    private var pendingOwner: DownloadProfileOwner? = null

    fun request(
        owner: DownloadProfileOwner,
        isCurrent: (DownloadProfileOwner) -> Boolean,
        drain: (DownloadProfileOwner) -> Unit,
    ) {
        val admitted = synchronized(lock) {
            if (!isCurrent(owner)) return@synchronized false
            pendingOwner = owner
            if (draining) false else {
                draining = true
                true
            }
        }
        if (!admitted) return
        try {
            while (true) {
                val next = synchronized(lock) {
                    pendingOwner.also {
                        pendingOwner = null
                        if (it == null) draining = false
                    }
                } ?: return
                if (isCurrent(next)) drain(next)
            }
        } catch (failure: Throwable) {
            synchronized(lock) {
                pendingOwner = null
                draining = false
            }
            throw failure
        }
    }
}

/** Retire only the exact terminal operation, then wake the owner's queue after a real transition. */
internal fun <Handle> completeOwnedDownloadOperation(
    key: DownloadOperationKey,
    generation: Long,
    activeOperations: MutableMap<DownloadOperationKey, Long>,
    activeHandles: MutableMap<DownloadOperationKey, Handle>,
    update: () -> Boolean,
    requestDrain: (DownloadProfileOwner) -> Unit,
) {
    if (activeOperations[key] != generation) return
    val changed = try {
        update()
    } finally {
        if (activeOperations[key] == generation) {
            activeOperations.remove(key)
            activeHandles.remove(key)
        }
    }
    if (changed) requestDrain(key.owner)
}
