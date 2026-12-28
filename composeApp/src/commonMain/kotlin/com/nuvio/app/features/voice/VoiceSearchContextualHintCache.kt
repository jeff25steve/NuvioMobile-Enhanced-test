package com.nuvio.app.features.voice

import com.nuvio.app.features.profiles.ProfileSettingsOwner
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * One in-memory hint snapshot, bound to an exact ready profile settings selection.
 * The caller reads and publishes under ProfileRepository.runIfCurrentSettingsOwner;
 * the local lock also serializes explicit clearing during account/profile reset.
 */
internal class VoiceSearchContextualHintCache {
    private val lock = SynchronizedObject()
    private var owner: ProfileSettingsOwner? = null
    private var phrases: List<String> = emptyList()

    fun read(currentOwner: ProfileSettingsOwner): List<String> = synchronized(lock) {
        if (owner != currentOwner) {
            owner = null
            phrases = emptyList()
        }
        phrases
    }

    fun isCachedFor(currentOwner: ProfileSettingsOwner): Boolean = synchronized(lock) {
        owner == currentOwner
    }

    fun publish(currentOwner: ProfileSettingsOwner, newPhrases: List<String>) = synchronized(lock) {
        owner = currentOwner
        phrases = newPhrases
    }

    fun clear() = synchronized(lock) {
        owner = null
        phrases = emptyList()
    }
}
