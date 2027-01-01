package com.nuvio.app.features.downloads

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The exact existing queue selection plus the selected sources' declared sizes.
 * This is not a disk-space or final transfer-size guarantee.
 */
internal data class BatchQueuePreflight(
    val items: List<BatchQueueItem>,
    val knownDeclaredBytes: Long,
    val unknownSizeCount: Int,
    val hasOverflow: Boolean,
)

/**
 * Atomically retire the rendered plan. A background source update may arrive
 * before admission, but it must never change which immutable plan gets queued.
 * StateFlow conflates equal values; equal copies have the same planInstance and
 * the same queue facts, while a reopened plan has a new session identity.
 */
internal fun MutableStateFlow<BatchDownloadPlan?>.claimBatchQueuePlan(expected: BatchDownloadPlan): Boolean =
    value === expected && compareAndSet(expected, null)

internal fun buildBatchQueuePreflight(plan: BatchDownloadPlan): BatchQueuePreflight {
    var knownBytes = 0L
    var unknownCount = 0
    var overflow = false
    val items = plan.seasonsToSource
        .flatMap { season ->
            plan.seasonPlans[season]?.episodes.orEmpty().mapNotNull { item ->
                val key = item.episode.batchKey(season)
                if (!plan.isSingleTitle && key !in plan.selectedEpisodeKeys) return@mapNotNull null
                val stream = item.streamCandidate ?: return@mapNotNull null
                // Follow the same selected-candidate admission for both the
                // preview and actual queue. Unknown sizes do not exclude an item.
                val size = item.sizeBytes
                if (size == null || size <= 0L) {
                    unknownCount++
                } else if (Long.MAX_VALUE - knownBytes < size) {
                    knownBytes = Long.MAX_VALUE
                    overflow = true
                } else {
                    knownBytes += size
                }
                BatchQueueItem(season, item.episode, stream)
            }
        }
        .sortedWith(compareBy({ it.episode.season ?: 0 }, { it.episode.episode ?: 0 }))
    return BatchQueuePreflight(items, knownBytes, unknownCount, overflow)
}
