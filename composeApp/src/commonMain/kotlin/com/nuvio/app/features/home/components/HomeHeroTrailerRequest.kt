package com.nuvio.app.features.home.components

/**
 * One composition-owned trailer resolution. Force-stop is synchronous even
 * when the effect has not started yet; late results cannot revive it.
 * All calls are on the owning UI scope, like the existing playback controller.
 */
internal class HomeHeroTrailerRequest(
    private val ownerEpoch: Long? = null,
    private val isOwnerCurrent: (Long?) -> Boolean = { true },
) {
    private var active = true
    private var begun = false
    private var cancelPending: (() -> Unit)? = null

    fun begin(cancel: () -> Unit): Boolean {
        if (!active || begun || !isSessionCurrent()) return false
        begun = true
        cancelPending = cancel
        return true
    }

    fun canPublish(current: HomeHeroTrailerRequest): Boolean = active && current === this && isSessionCurrent()

    fun isSessionCurrent(): Boolean = isOwnerCurrent(ownerEpoch)

    fun complete() {
        cancelPending = null
    }

    fun retire() {
        if (!active) return
        active = false
        val cancel = cancelPending
        cancelPending = null
        cancel?.invoke()
    }
}

/** Existing Home trailer resume positions, retained only within one observed UI owner session. */
internal class HomeHeroTrailerPositionStore {
    private var activeEpoch: Long? = null
    private val positions = mutableMapOf<String, Long>()

    fun activate(epoch: Long?, isCurrent: (Long?) -> Boolean) {
        if (!isCurrent(epoch)) {
            retireIfStale(activeEpoch, isCurrent)
            return
        }
        if (activeEpoch == epoch) return
        positions.clear()
        activeEpoch = epoch
    }

    fun retireIfStale(epoch: Long?, isCurrent: (Long?) -> Boolean) {
        if (activeEpoch == epoch && !isCurrent(epoch)) {
            positions.clear()
            activeEpoch = null
        }
    }

    fun get(epoch: Long?, key: String, isCurrent: (Long?) -> Boolean): Long =
        if (activeEpoch == epoch && isCurrent(epoch)) positions[key] ?: 0L else 0L

    fun set(epoch: Long?, key: String, positionMs: Long, isCurrent: (Long?) -> Boolean) {
        if (activeEpoch == epoch && isCurrent(epoch) && positionMs > 0L) positions[key] = positionMs
    }

    fun clear(epoch: Long?, key: String, isCurrent: (Long?) -> Boolean) {
        if (activeEpoch == epoch && isCurrent(epoch)) positions.remove(key)
    }
}
