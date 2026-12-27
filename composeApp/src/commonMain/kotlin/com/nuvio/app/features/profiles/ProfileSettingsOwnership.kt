package com.nuvio.app.features.profiles

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A ready local settings selection, not just a reusable numeric profile index. */
internal data class ProfileSettingsOwner(val profileId: Int, val revision: Long)

/**
 * Coordinates synchronous profile index publication and local settings commits.
 * Never perform a suspending action, network request, or acquire an auth lock
 * inside this boundary. Remote operations acquire auth ownership first.
 */
internal class ProfileSettingsOwnership(initialProfileId: Int) {
    private val lock = SynchronizedObject()
    private var profileId = initialProfileId
    private var revision = 0L
    private val mutableRevocations = MutableStateFlow(0L)
    val revocations = mutableRevocations.asStateFlow()
    private var availabilityRevision = 0L
    private val mutableAvailability = MutableStateFlow(0L)
    /** Retry signal for a successfully loaded profile, not an ownership token. */
    val availability = mutableAvailability.asStateFlow()

    private fun notifyRevocation(next: Long) {
        mutableRevocations.update { maxOf(it, next) }
    }
    private var ready = false
    private val selectingState = MutableStateFlow(false)
    private var selecting: Boolean
        get() = selectingState.value
        set(value) { selectingState.value = value }

    fun publishProfileIndex(next: Int, publish: () -> Unit) {
        var changed: Long? = null
        try {
            synchronized(lock) {
                if (next != profileId) {
                    profileId = next
                    revision += 1
                    changed = revision
                    ready = false
                    selecting = false
                }
                publish()
            }
        } finally {
            changed?.let(::notifyRevocation)
        }
    }

    /** Even selecting the same index again reloads settings and invalidates older reads. */
    fun beginSelection(next: Int, publish: () -> Unit): ProfileSettingsOwner {
        var changed: Long? = null
        try {
            return synchronized(lock) {
                profileId = next
                revision += 1
                changed = revision
                ready = false
                selecting = true
                publish()
                ProfileSettingsOwner(profileId, revision)
            }
        } finally {
            changed?.let(::notifyRevocation)
        }
    }

    fun invalidate(publish: () -> Unit = {}) {
        var changed: Long? = null
        try {
            synchronized(lock) {
                revision += 1
                changed = revision
                ready = false
                selecting = false
                publish()
            }
        } finally {
            changed?.let(::notifyRevocation)
        }
    }

    fun finishSelection(owner: ProfileSettingsOwner): Boolean {
        var available: Long? = null
        val accepted = synchronized(lock) {
            if (owner.profileId != profileId || owner.revision != revision) return@synchronized false
            if (!selecting && !ready) return@synchronized false
            selecting = false
            if (!ready) {
                ready = true
                available = ++availabilityRevision
            }
            true
        }
        // Publish after releasing ownership; late notifications cannot move backwards.
        available?.let { next -> mutableAvailability.update { maxOf(it, next) } }
        return accepted
    }

    fun cancelSelection(owner: ProfileSettingsOwner) = synchronized(lock) {
        if (owner.profileId == profileId && owner.revision == revision) selecting = false
    }

    /** Do not replace the active index from a background list pull mid-reload. */
    fun <T> runIfNotSelecting(block: () -> T): T? = synchronized(lock) {
        if (selecting) null else block()
    }

    /** Await an existing local reload without repeating a remote list request. */
    suspend fun awaitSelectionSettled() {
        selectingState.first { !it }
    }

    fun capture(profile: Int): ProfileSettingsOwner? = synchronized(lock) {
        if (!ready || profile != profileId) null else ProfileSettingsOwner(profileId, revision)
    }

    fun <T> runIfCurrent(owner: ProfileSettingsOwner, block: () -> T): T? = synchronized(lock) {
        if (!ready || owner.profileId != profileId || owner.revision != revision) null else block()
    }
}
