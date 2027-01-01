package com.nuvio.app.features.plugins

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** A process-local, opaque source revision. Existing settings storage semantics stay unchanged. */
internal class PluginSettingsSearchRevision {
    private val lock = SynchronizedObject()
    private val token = MutableStateFlow(Any())
    val current: Any get() = synchronized(lock) { token.value }
    val changes: Flow<Unit> = token.map { Unit }.flowOn(Dispatchers.Default)

    /** Read/write the existing setting under the same token admission lock, retaining no payload. */
    fun saveIfChanged(read: () -> String?, payload: String, write: () -> Unit) {
        synchronized(lock) {
            if (read() == payload) return
            write()
            if (read() == payload) token.value = Any()
        }
    }
}

internal val pluginSettingsSearchRevision = PluginSettingsSearchRevision()
