package com.nuvio.app.core.auth

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Identifies the AuthRepository session-status collector that currently owns auth state.
 * A generation check and its state publication can be performed under the same lock so a
 * collector invalidated by a backend switch cannot publish afterwards.
 */
internal class AuthSessionGeneration {
    private val lock = SynchronizedObject()
    private var value = 0L
    private val mutableRevisions = MutableStateFlow(0L)
    val revisions = mutableRevisions.asStateFlow()

    fun begin(): Long = advance()

    private fun advance(): Long {
        val next = synchronized(lock) { ++value }
        // Publish outside the generation lock; concurrent notifications never move backwards.
        mutableRevisions.update { maxOf(it, next) }
        return next
    }

    fun current(): Long = synchronized(lock) { value }

    fun invalidate(): Long = advance()

    fun isCurrent(candidate: Long): Boolean = synchronized(lock) {
        value == candidate
    }

    fun runIfCurrent(candidate: Long, block: () -> Unit): Boolean = synchronized(lock) {
        if (value != candidate) return@synchronized false
        block()
        true
    }
}
