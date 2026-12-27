package com.nuvio.app.features.player

import java.lang.ref.WeakReference

/** A view attachment identity, not merely the latest view when a queued callback runs. */
internal class SidecarViewBinding<V : Any> {
    internal class Token<V : Any>(view: V) {
        val ref = WeakReference(view)
    }

    @Volatile
    private var current: Token<V>? = null

    /** Same-view recomposition is not a new attachment; detach/reattach is. */
    fun bind(view: V?): Boolean {
        val previous = current
        if (view == null) {
            if (previous == null) return false
            current = null
            return true
        }
        if (previous?.ref?.get() === view) return false
        current = Token(view)
        return true
    }

    fun current(): Token<V>? = current

    fun isCurrent(token: Token<V>): Boolean =
        current === token && token.ref.get() != null

    fun runIfCurrent(token: Token<V>, action: (V) -> Unit): Boolean {
        if (current !== token) return false
        val view = token.ref.get() ?: return false
        action(view)
        return true
    }
}
