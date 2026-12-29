package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One ready local owner and one app-content lifetime, without storing any owner data. */
internal class ResumePromptOwner(
    private val lease: MetadataAccessOwner,
    contentGeneration: Int,
    private val isRuntimeCurrent: () -> Boolean,
) {
    private data class Key(val leaseKey: Any, val contentGeneration: Int) {
        override fun toString(): String = "ResumePromptOwnerKey"
    }

    val key: Any = Key(lease.key, contentGeneration)

    fun isCurrent(): Boolean = readIfCurrent { true } == true

    /** Existing auth/profile fence; the action must be short, synchronous and local. */
    fun <T> readIfCurrent(action: () -> T): T? {
        if (!isRuntimeCurrent()) return null
        return lease.readIfCurrent {
            if (isRuntimeCurrent()) action() else null
        }
    }

    override fun toString(): String = "ResumePromptOwner"
}

/** Consume only under the captured owner. Never publish a result for a retired request. */
internal suspend fun <T> consumeResumePromptWhileCurrent(
    owner: ResumePromptOwner,
    consumeMarker: () -> String?,
    load: suspend (String) -> T?,
): T? {
    currentCoroutineContext().ensureActive()
    val marker = owner.readIfCurrent(consumeMarker)?.takeIf(String::isNotBlank) ?: return null
    currentCoroutineContext().ensureActive()
    if (!owner.isCurrent()) return null
    val result = load(marker)
    currentCoroutineContext().ensureActive()
    return owner.readIfCurrent { result }
}
