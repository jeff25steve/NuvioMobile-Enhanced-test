package com.nuvio.app.features.voice

import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.CachedProfileAssociation
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal data class VoiceSearchHintOwner(
    val settingsOwner: ProfileSettingsOwner,
    val association: CachedProfileAssociation,
)

/**
 * One in-memory hint snapshot, bound to an exact ready profile settings selection and account row.
 * The caller reads and publishes under ProfileRepository.runIfCurrentCachedProfileAssociation;
 * the local lock also serializes explicit clearing during account/profile reset.
 */
internal class VoiceSearchContextualHintCache {
    private val lock = SynchronizedObject()
    private var owner: VoiceSearchHintOwner? = null
    private var phrases: List<String> = emptyList()

    fun read(currentOwner: VoiceSearchHintOwner): List<String> = synchronized(lock) {
        if (owner != currentOwner) {
            owner = null
            phrases = emptyList()
        }
        phrases
    }

    fun isCachedFor(currentOwner: VoiceSearchHintOwner): Boolean = synchronized(lock) {
        owner == currentOwner
    }

    fun publish(currentOwner: VoiceSearchHintOwner, newPhrases: List<String>) = synchronized(lock) {
        owner = currentOwner
        phrases = newPhrases
    }

    fun clear() = synchronized(lock) {
        owner = null
        phrases = emptyList()
    }
}
