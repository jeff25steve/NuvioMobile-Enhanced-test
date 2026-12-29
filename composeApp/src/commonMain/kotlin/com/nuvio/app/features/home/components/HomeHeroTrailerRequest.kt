package com.nuvio.app.features.home.components

/**
 * One composition-owned trailer resolution. Force-stop is synchronous even
 * when the effect has not started yet; late results cannot revive it.
 * All calls are on the owning UI scope, like the existing playback controller.
 */
internal class HomeHeroTrailerRequest {
    private var active = true
    private var begun = false
    private var cancelPending: (() -> Unit)? = null

    fun begin(cancel: () -> Unit): Boolean {
        if (!active || begun) return false
        begun = true
        cancelPending = cancel
        return true
    }

    fun canPublish(current: HomeHeroTrailerRequest): Boolean = active && current === this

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
