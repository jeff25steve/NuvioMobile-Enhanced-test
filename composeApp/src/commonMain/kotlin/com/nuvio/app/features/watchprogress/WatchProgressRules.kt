package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.watching.domain.DefaultContinueWatchingLimit
import com.nuvio.app.features.watching.domain.WatchingContentRef
import com.nuvio.app.features.watching.domain.WatchingProgressRecord
import com.nuvio.app.features.watching.domain.continueWatchingProgressEntries
import com.nuvio.app.features.watching.domain.isProgressComplete
import com.nuvio.app.features.watching.domain.isSeriesLikeWatchingContentType
import com.nuvio.app.features.watching.domain.resumeProgressForSeries
import com.nuvio.app.features.watching.domain.shouldStoreProgress
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val ContinueWatchingLimit = DefaultContinueWatchingLimit
private const val WatchProgressSnapshotConflictToleranceMs = 1_000L

@Serializable
internal data class StoredWatchProgressPayload(
    val entries: List<WatchProgressEntry> = emptyList(),
    val lastSuccessfulPushEpochMs: Long = 0L,
    val deltaCursorEventId: Long = 0L,
    val deltaInitialized: Boolean = false,
    val dirtyProgressKeys: Set<String> = emptySet(),
)

internal object WatchProgressCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        // This is the private disk format. Missing fields are read with the same
        // defaults as old snapshots, including the local source and empty dirty set.
        encodeDefaults = false
    }

    fun decodeEntries(payload: String): List<WatchProgressEntry> =
        decodePayload(payload).entries

    fun decodePayload(payload: String): StoredWatchProgressPayload =
        runCatching {
            json.decodeFromString<StoredWatchProgressPayload>(payload).let { storedPayload ->
                val byKey = storedPayload.entries.newestByProgressKey(WatchProgressEntry::normalizedCompletion)
                storedPayload.copy(
                    entries = byKey.values.sortedWith(watchProgressEntryFreshnessComparator.reversed()),
                    dirtyProgressKeys = storedPayload.dirtyProgressKeys.filterTo(linkedSetOf()) { it in byKey },
                )
            }
        }.getOrDefault(StoredWatchProgressPayload())

    fun encodeEntries(entries: Collection<WatchProgressEntry>): String =
        encodePayload(
            entries = entries,
            lastSuccessfulPushEpochMs = 0L,
            deltaCursorEventId = 0L,
            deltaInitialized = false,
        )

    fun encodePayload(
        entries: Collection<WatchProgressEntry>,
        lastSuccessfulPushEpochMs: Long,
        deltaCursorEventId: Long,
        deltaInitialized: Boolean,
        dirtyProgressKeys: Set<String> = emptySet(),
    ): String =
        json.encodeToString(
            StoredWatchProgressPayload(
                entries = entries
                    .newestByProgressKey()
                    .values
                    .sortedWith(watchProgressEntryFreshnessComparator.reversed()),
                lastSuccessfulPushEpochMs = lastSuccessfulPushEpochMs,
                deltaCursorEventId = deltaCursorEventId,
                deltaInitialized = deltaInitialized,
                dirtyProgressKeys = dirtyProgressKeys,
            ),
        )
}

internal fun shouldStoreWatchProgress(
    positionMs: Long,
    durationMs: Long,
): Boolean = shouldStoreProgress(positionMs = positionMs, durationMs = durationMs)

internal fun isWatchProgressComplete(
    positionMs: Long,
    durationMs: Long,
    isEnded: Boolean,
    completionFraction: Double? = null,
): Boolean = isProgressComplete(
    positionMs = positionMs,
    durationMs = durationMs,
    isEnded = isEnded,
    completionFraction = completionFraction,
)

internal fun List<WatchProgressEntry>.resumeEntryForSeries(metaId: String): WatchProgressEntry? {
    val normalizedMetaId = metaId.trim()
    if (normalizedMetaId.isEmpty()) return null
    // Resolve duplicates globally first. An opaque key can move to another parent.
    val candidates = newestByProgressKey()
    val contentCandidates = candidates.values.filter { entry ->
        entry.parentMetaId.trim() == normalizedMetaId
    }
    val seed = contentCandidates.firstOrNull() ?: return null
    val hasSeriesCandidate = contentCandidates.any { entry ->
        entry.parentMetaType.isSeriesLikeWatchingContentType()
    }
    val requestedType = if (hasSeriesCandidate) "series" else seed.parentMetaType

    return resumeProgressForSeries(
        content = WatchingContentRef(type = requestedType, id = normalizedMetaId),
        progressRecords = contentCandidates.map(WatchProgressEntry::toDomainProgressRecord),
    )?.let { record ->
        candidates[record.identityKey]
    }
}

internal fun List<WatchProgressEntry>.continueWatchingEntries(
    limit: Int = ContinueWatchingLimit,
): List<WatchProgressEntry> {
    require(limit >= 0) { "Requested element count $limit is less than zero." }
    if (limit == 0 || isEmpty()) return emptyList()

    val selectionByProgressKey = LinkedHashMap<String, WatchProgressEntry>()
    for (rawEntry in this) {
        // Preserve the pre-dedup filter for malformed negative positions. For normal
        // started rows the domain projection can decide completion once, after dedup.
        if (rawEntry.lastPositionMs < 0L) {
            if (!rawEntry.isEffectivelyCompleted && !rawEntry.shouldTreatAsInProgressForContinueWatching()) continue
        } else if (!rawEntry.hasContinueWatchingPosition() && !rawEntry.isEffectivelyCompleted) {
            continue
        }

        val entry = rawEntry.withResolvedProgressKey()
        val key = checkNotNull(entry.progressKey)
        val existing = selectionByProgressKey[key]
        if (existing == null || entry.isFresherThan(existing)) {
            selectionByProgressKey[key] = entry
        }
    }

    val domainRecords = ArrayList<WatchingProgressRecord>(selectionByProgressKey.size)
    for (entry in selectionByProgressKey.values) {
        domainRecords += entry.toDomainProgressRecord()
    }
    val domainEntries = continueWatchingProgressEntries(
        progressRecords = domainRecords,
        limit = limit,
    )
    if (domainEntries.isEmpty()) return emptyList()
    val identityKeys = domainEntries.mapTo(mutableSetOf()) { record -> record.identityKey }

    val result = ArrayList<WatchProgressEntry>(minOf(selectionByProgressKey.size, identityKeys.size))
    // Selection already removed completed rows. Preserve insertion order on
    // equal timestamps, including ties between movies and series.
    for ((key, entry) in selectionByProgressKey) {
        if (key in identityKeys) result += entry
    }
    result.sortByDescending { it.lastUpdatedEpochMs }
    return result
}

private fun WatchProgressEntry.hasContinueWatchingPosition(): Boolean =
    source != WatchProgressSourceTraktHistory &&
        source != WatchProgressSourceTraktShowProgress &&
        (lastPositionMs > 0L || (normalizedProgressPercent ?: 0f) > 0f)

internal fun WatchProgressEntry.shouldTreatAsInProgressForContinueWatching(): Boolean =
    hasContinueWatchingPosition() && !completedAtNormalizedPosition()

internal fun WatchProgressEntry.shouldUseAsCompletedSeedForContinueWatching(): Boolean {
    val entry = normalizedCompletion()
    if (isMalformedNextUpSeedContentId(entry.parentMetaId)) return false
    return entry.isEffectivelyCompleted
}

internal fun shouldReplaceProgressSnapshotEntry(
    existing: WatchProgressEntry,
    candidate: WatchProgressEntry,
): Boolean {
    val normalizedExisting = existing.normalizedCompletion()
    val normalizedCandidate = candidate.normalizedCompletion()
    val existingInProgress = normalizedExisting.shouldTreatAsInProgressForContinueWatching()
    val candidateInProgress = normalizedCandidate.shouldTreatAsInProgressForContinueWatching()
    if (existingInProgress != candidateInProgress) {
        val inProgressEntry = if (candidateInProgress) normalizedCandidate else normalizedExisting
        val completedEntry = if (candidateInProgress) normalizedExisting else normalizedCandidate
        val inProgressIsCurrentEnough =
            inProgressEntry.lastUpdatedEpochMs >= completedEntry.lastUpdatedEpochMs - WatchProgressSnapshotConflictToleranceMs
        return if (candidateInProgress) inProgressIsCurrentEnough else !inProgressIsCurrentEnough
    }
    return normalizedCandidate.lastUpdatedEpochMs > normalizedExisting.lastUpdatedEpochMs
}

internal fun shouldCascadeCompletedProgressToWatchedHistory(
    entry: WatchProgressEntry,
    providerOwnsCompletedHistory: Boolean,
): Boolean = !providerOwnsCompletedHistory && entry.normalizedCompletion().isCompleted

internal fun String?.isSeriesTypeForContinueWatching(): Boolean =
    equals("series", ignoreCase = true) || equals("tv", ignoreCase = true)

internal fun isMalformedNextUpSeedContentId(contentId: String?): Boolean {
    val trimmed = contentId?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    return when (trimmed.lowercase()) {
        "tmdb", "imdb", "trakt", "tmdb:", "imdb:", "trakt:" -> true
        else -> false
    }
}

private fun WatchProgressEntry.completedAtNormalizedPosition(): Boolean =
    if (lastPositionMs < 0L) normalizedCompletion().isEffectivelyCompleted else isEffectivelyCompleted

private fun WatchProgressEntry.toDomainProgressRecord(): WatchingProgressRecord =
    WatchingProgressRecord(
        content = WatchingContentRef(type = parentMetaType, id = parentMetaId),
        videoId = videoId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        lastUpdatedEpochMs = lastUpdatedEpochMs,
        lastPositionMs = lastPositionMs.coerceAtLeast(0L),
        isCompleted = completedAtNormalizedPosition(),
        episodeTitle = episodeTitle,
        episodeThumbnail = episodeThumbnail,
        identityKey = resolvedProgressKey(),
    )
