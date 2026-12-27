package com.nuvio.app.features.debrid

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn

internal enum class DebridCredentialCommit {
    Committed, Invalid, Stale,
}

/** A local credential dialog's original account and ready profile, never a new active profile. */
internal class DebridCredentialOperation(
    private val ownerChanges: Flow<Unit> = emptyFlow(),
    private val fence: (() -> Unit) -> Boolean,
) {
    fun runIfCurrent(action: () -> Unit): Boolean = fence(action)

    fun isCurrent(): Boolean = runIfCurrent {}

    suspend fun awaitRevocation() {
        if (!isCurrent()) return
        ownerChanges.first { !isCurrent() }
    }

    fun <T> readIfCurrent(action: () -> T): T? {
        var result: T? = null
        runIfCurrent { result = action() }
        return result
    }

    /** A terminal poll result may consume only the session it originally started or restored. */
    fun <T : Any> commitPending(expected: T, read: () -> T?, commit: () -> Unit): Boolean {
        var committed = false
        runIfCurrent {
            if (read() == expected) {
                commit()
                committed = true
            }
        }
        return committed
    }

    suspend fun validateAndCommit(
        validate: suspend () -> Boolean,
        commit: () -> Unit,
    ): DebridCredentialCommit {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return DebridCredentialCommit.Stale
        val valid = validate()
        currentCoroutineContext().ensureActive()
        if (!valid) return if (isCurrent()) DebridCredentialCommit.Invalid else DebridCredentialCommit.Stale
        return if (runIfCurrent(commit)) DebridCredentialCommit.Committed else DebridCredentialCommit.Stale
    }
}

internal fun captureDebridCredentialOperation(): DebridCredentialOperation? {
    val identity = AuthRepository.captureOpenSessionLease() ?: return null
    val profile = ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId) ?: return null
    val changes = combine(
        AuthRepository.openSessionOwnershipChanges,
        ProfileRepository.profileSettingsRevocations,
    ) { _, _ -> Unit }.flowOn(Dispatchers.Default)
    val operation = DebridCredentialOperation(changes) { action ->
        var ran = false
        AuthRepository.runIfOpenSessionLeaseCurrent(identity) {
            ProfileRepository.runIfCurrentSettingsOwner(profile) {
                action()
                ran = true
            }
        }
        ran
    }
    return operation.takeIf { it.isCurrent() }
}
