package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Only UI facts that may change independently from the transfer's byte progress. */
internal data class DownloadStructuralSummary(
    val playbackAvailabilityRevision: Long = 0L,
    val hasActiveDownloads: Boolean = false,
)

internal fun couldChangeDownloadPlaybackAvailability(before: DownloadItem, after: DownloadItem): Boolean =
    before.status == DownloadStatus.Completed || after.status == DownloadStatus.Completed

/**
 * Exact completed inventory, ordered as the repository resolves candidates. No cached
 * filesystem result: playback still performs its existing current local-file resolution.
 */
internal class DownloadStructuralProjection {
    private data class CompletedKey(
        val id: String,
        val videoId: String,
        val contentType: String,
        val parentMetaId: String,
        val parentMetaType: String,
        val seasonNumber: Int?,
        val episodeNumber: Int?,
        val fileName: String,
        val localFileUri: String?,
    )

    private val lock = SynchronizedObject()
    private var completedKeys: List<CompletedKey> = emptyList()
    private var summary = DownloadStructuralSummary()

    fun update(
        items: List<DownloadItem>,
        forceOwnerReset: Boolean = false,
        completedMayHaveChanged: Boolean = true,
        activeMayHaveChanged: Boolean = true,
        expectedPlaybackRevision: Long? = null,
        expectedHasActive: Boolean? = null,
    ): DownloadStructuralSummary = synchronized(lock) {
        var revision = summary.playbackAvailabilityRevision
        var hasActive = summary.hasActiveDownloads
        val unexpectedPrevious = (expectedPlaybackRevision != null && expectedPlaybackRevision != revision) ||
            (expectedHasActive != null && expectedHasActive != hasActive)
        if (forceOwnerReset || completedMayHaveChanged || unexpectedPrevious) {
            val nextKeys = buildList {
                for (item in items) {
                    if (item.status == DownloadStatus.Completed) {
                        add(CompletedKey(
                            item.id, item.videoId, item.contentType, item.parentMetaId, item.parentMetaType,
                            item.seasonNumber, item.episodeNumber, item.fileName, item.localFileUri,
                        ))
                    }
                }
            }
            if (forceOwnerReset || nextKeys != completedKeys) {
                completedKeys = nextKeys
                revision++
            }
        }
        if (forceOwnerReset || activeMayHaveChanged || unexpectedPrevious) {
            hasActive = items.any { it.isActive }
        }
        if (revision != summary.playbackAvailabilityRevision || hasActive != summary.hasActiveDownloads) {
            summary = DownloadStructuralSummary(revision, hasActive)
        }
        summary
    }
}
