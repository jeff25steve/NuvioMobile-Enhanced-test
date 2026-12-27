package com.nuvio.app.features.player

import java.lang.ref.WeakReference

/** Main-thread-only, process-wide ownership of the delayed remote stop. */
internal class CastBridgeStopGate<S : Any, C : Any> {
    internal class Owner
    internal class Ticket<S : Any, C : Any>(
        val session: S,
        val client: C,
        val contentId: String,
    )

    // A missed lifecycle callback must not retain an abandoned bridge forever.
    private val active = mutableListOf<WeakReference<Owner>>()
    private var pending: Ticket<S, C>? = null

    fun start(owner: Owner) {
        active.removeAll { it.get() == null }
        if (active.none { it.get() === owner }) active += WeakReference(owner)
        pending = null
    }

    fun release(owner: Owner, session: S?, client: C?, contentId: String?): Ticket<S, C>? {
        val wasActive = active.any { it.get() === owner }
        active.removeAll { it.get() == null || it.get() === owner }
        // A late duplicate dispose cannot cancel another bridge's ticket.
        if (!wasActive || active.isNotEmpty()) return null
        if (session == null || client == null || contentId == null) return null
        return Ticket(session, client, contentId).also { pending = it }
    }

    fun runIfCurrent(
        ticket: Ticket<S, C>,
        frameworkSession: S?,
        frameworkClient: C?,
        acknowledgedContentId: String?,
        action: () -> Unit,
    ): Boolean {
        if (pending !== ticket) return false
        pending = null
        active.removeAll { it.get() == null }
        if (active.isNotEmpty() ||
            ticket.session !== frameworkSession ||
            ticket.client !== frameworkClient ||
            ticket.contentId != acknowledgedContentId
        ) return false
        action()
        return true
    }
}
