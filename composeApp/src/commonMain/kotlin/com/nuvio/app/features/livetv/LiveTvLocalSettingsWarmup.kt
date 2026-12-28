package com.nuvio.app.features.livetv

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Local warmup ownership only; these identifiers are never logged or exported. */
internal data class LiveTvLocalSettingsOwner(
    val accountUserId: String,
    val profileIndex: Int,
    val profileRevision: Long,
) {
    override fun toString(): String = "LiveTvLocalSettingsOwner"
}

internal data class LiveTvLocalSettingsTicket(
    val owner: LiveTvLocalSettingsOwner,
    val generation: Long,
)

/**
 * Read outside Main, publishing only on the owning state dispatcher. An obsolete
 * startup ticket is never retried: explicit reset can invalidate local settings before
 * the owning account and profile fields change.
 */
internal suspend fun <T> runLiveTvLocalSettingsWarmup(
    stateDispatcher: CoroutineDispatcher,
    readDispatcher: CoroutineDispatcher,
    begin: () -> LiveTvLocalSettingsTicket?,
    read: suspend () -> T,
    publishIfCurrent: (LiveTvLocalSettingsTicket, T) -> Unit,
) {
    val ticket = withContext(stateDispatcher) { begin() } ?: return
    val snapshot = withContext(readDispatcher) { read() }
    withContext(stateDispatcher) { publishIfCurrent(ticket, snapshot) }
}
