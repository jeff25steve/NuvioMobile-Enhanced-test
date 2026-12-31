package com.nuvio.app.features.streams

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile

/**
 * Availability enrichment must not hold independently executable HTTP rows behind
 * unrelated torrent checks. A preview is still loading and only the checked final
 * group may publish resolver-dependent rows or settle the provider.
 */
internal suspend fun emitProgressiveAddonAvailability(
    group: AddonStreamGroup,
    hasPendingAvailability: Boolean,
    finishAvailability: suspend () -> AddonStreamGroup,
    emit: (StreamLoadCompletion.Addon) -> Unit,
) {
    currentCoroutineContext().ensureActive()
    if (!hasPendingAvailability) {
        emit(StreamLoadCompletion.Addon(group))
        return
    }

    val directRows = group.streams.filter { stream ->
        // Do not temporarily promote a group's direct-debrid rank or expose a
        // resolver-dependent candidate before the existing availability check.
        val url = stream.playableDirectUrl
        !stream.isDirectDebridStream && url != null &&
            (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))
    }
    if (directRows.isNotEmpty()) {
        emit(StreamLoadCompletion.Addon(
            group = group.copy(streams = directRows, isLoading = true),
            availabilityPreview = true,
        ))
    }

    val checked = finishAvailability()
    currentCoroutineContext().ensureActive()
    emit(StreamLoadCompletion.Addon(checked))
}

/** A catch-up collector must not see an outdated preview after its final group is already known. */
internal fun List<StreamLoadCompletion>.shouldReplayStreamCompletion(index: Int, invalidated: Boolean): Boolean {
    val preview = this[index] as? StreamLoadCompletion.Addon ?: return true
    if (!preview.availabilityPreview) return true
    if (invalidated) return false
    for (laterIndex in index + 1 until size) {
        val later = this[laterIndex] as? StreamLoadCompletion.Addon ?: continue
        if (!later.availabilityPreview && later.group.addonId == preview.group.addonId) return false
    }
    return true
}

/** The shared search owns its journal; retirement and late publication are mutually exclusive. */
internal data class StreamSearchProgress(
    val completions: List<StreamLoadCompletion> = emptyList(),
    val isComplete: Boolean = false,
    val invalidated: Boolean = false,
    val pluginWorkSkipped: Boolean = false,
    val allowPluginScrapingDuringPlayback: Boolean = false,
) {
    fun append(completion: StreamLoadCompletion): StreamSearchProgress =
        if (invalidated || isComplete) this else copy(completions = completions + completion)

    fun invalidate(): StreamSearchProgress = copy(isComplete = true, invalidated = true)
}

/** Each collector has its own cursor into the append-only journal. */
internal fun StateFlow<StreamSearchProgress>.completionsForCollector(): Flow<StreamLoadCompletion> = flow {
    var emitted = 0
    emitAll(transformWhile { progress ->
        while (emitted < progress.completions.size) {
            val index = emitted++
            // A preceding emit may suspend. A final group that arrived in the
            // meantime must supersede its preview before catch-up resumes.
            val latest = value
            if (latest.completions.shouldReplayStreamCompletion(index, latest.invalidated)) {
                emit(latest.completions[index])
            }
        }
        !progress.isComplete
    })
}
