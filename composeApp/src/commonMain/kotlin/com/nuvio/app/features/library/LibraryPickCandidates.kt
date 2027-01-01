package com.nuvio.app.features.library

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.isUnreleased
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.random.Random

private const val MAX_LIBRARY_PICKS = 128

internal data class LibraryPickIdentity(val type: String, val id: String)

internal fun LibraryItem.pickIdentity() = LibraryPickIdentity(type, id)

private fun Char.isUnsafeLibraryPickText(): Boolean =
    code < 0x20 || code in 0x7f..0x9f || code == 0x061c ||
        code in 0x200e..0x200f || code in 0x202a..0x202e || code in 0x2066..0x2069

internal fun safeLibraryPickReleaseLabel(raw: String?): String? =
    raw?.takeIf { it.isNotBlank() && it.length <= 64 && it.none(Char::isUnsafeLibraryPickText) }

/** The input is the current local Library projection, not a second disk/network source. */
internal class LibraryPickInput(
    val items: List<LibraryItem>,
    val excluded: Set<LibraryPickIdentity>,
    val isPosterWatched: (LibraryItem) -> Boolean,
    private val current: () -> Boolean,
) {
    fun isCurrent(): Boolean = current()
}

internal class LibraryPickBatch(
    val items: List<LibraryItem>,
    private val current: () -> Boolean,
) {
    fun isCurrent(): Boolean = current()

    fun openIfCurrent(index: Int, open: (LibraryItem) -> Unit): Boolean {
        val item = items.getOrNull(index) ?: return false
        if (!isCurrent()) return false
        open(item)
        return true
    }
}

/** Only an optional user-triggered action, based on the exact already-visible local state. */
internal suspend fun captureLibraryPickInput(
    visibleState: LibraryUiState,
    visibleItems: List<LibraryItem>,
    isProjectionCurrent: () -> Boolean,
): LibraryPickInput? {
    if (visibleState.sourceMode != LibrarySourceMode.LOCAL || !visibleState.isLoaded ||
        visibleState.isLoading || visibleState.storedDataCorrupted || visibleItems.isEmpty()
    ) return null
    val owner = captureMetadataAccessOwner() ?: return null
    val watched = WatchedRepository.uiState.value
    if (!watched.isLoaded) return null
    val progress = WatchProgressRepository.uiState.value
    val fullyWatched = WatchedRepository.fullyWatchedSeriesKeys.value
    fun current(): Boolean = isProjectionCurrent() && owner.readIfCurrent {
        LibraryRepository.uiState.value === visibleState &&
            TrackingSettingsRepository.uiState.value.librarySourceMode == LibrarySourceMode.LOCAL &&
            WatchedRepository.uiState.value === watched &&
            WatchProgressRepository.uiState.value === progress &&
            WatchedRepository.fullyWatchedSeriesKeys.value == fullyWatched
    } == true
    if (!current()) return null
    // Full titles and individual watched episodes both disqualify a fresh start.
    val excluded = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        buildSet {
            watched.items.forEachIndexed { index, item ->
                if (index % 64 == 0) context.ensureActive()
                add(LibraryPickIdentity(item.type, item.id))
            }
            progress.entries.forEachIndexed { index, entry ->
                if (index % 64 == 0) context.ensureActive()
                if (entry.lastPositionMs > 0L || entry.isEffectivelyCompleted ||
                    (entry.normalizedProgressPercent ?: 0f) > 0f
                ) add(LibraryPickIdentity(entry.parentMetaType, entry.parentMetaId))
            }
        }
    }
    currentCoroutineContext().ensureActive()
    return LibraryPickInput(visibleItems, excluded, { item ->
        WatchingState.isPosterWatched(watched.watchedKeys, MetaPreview(item.id, item.type, item.name), fullyWatched)
    }, ::current).takeIf(LibraryPickInput::isCurrent)
}

/**
 * Reservoir sample over genuine eligible saved titles. The output is bounded and
 * randomized without replacement; no metadata, artwork or provider lookup.
 */
internal fun buildLibraryPickCandidates(
    input: LibraryPickInput,
    todayIsoDate: String,
    nowEpochMs: Long,
    random: Random = Random.Default,
    limit: Int = MAX_LIBRARY_PICKS,
    checkCancellation: () -> Unit = {},
): List<LibraryItem> {
    val cap = limit.coerceIn(0, MAX_LIBRARY_PICKS)
    if (cap == 0) return emptyList()
    val result = ArrayList<LibraryItem>(cap)
    val sampledKeys = HashSet<LibraryPickIdentity>(cap)
    var eligible = 0L
    for ((index, item) in input.items.withIndex()) {
        if (index % 64 == 0) checkCancellation()
        if ((item.type != "movie" && item.type != "series") || item.id.isBlank() || item.name.isBlank() ||
            item.name.length > 512 || item.name.any(Char::isUnsafeLibraryPickText)
        ) continue
        val identity = item.pickIdentity()
        if (item.effectiveStatus != TrackingListStatus.PLAN_TO_WATCH ||
            identity in input.excluded || input.isPosterWatched(item)
        ) continue
        if (MetaPreview(item.id, item.type, item.name, releaseInfo = item.releaseInfo)
                .isUnreleased(todayIsoDate, nowEpochMs)
        ) continue
        // Both actual Library local projection layouts are unique by typed
        // identity; also fail-safe against duplicates entering the output.
        if (identity in sampledKeys) continue
        eligible++
        if (result.size < cap) {
            result.add(item)
            sampledKeys.add(identity)
        } else {
            val position = random.nextLong(eligible)
            if (position < cap) {
                val previous = result[position.toInt()]
                sampledKeys.remove(previous.pickIdentity())
                result[position.toInt()] = item
                sampledKeys.add(identity)
            }
        }
    }
    checkCancellation()
    result.shuffle(random)
    return result
}

internal suspend fun prepareLibraryPickBatch(input: LibraryPickInput): LibraryPickBatch? {
    val selected = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        buildLibraryPickCandidates(
            input, CurrentDateProvider.todayIsoDate(), EpisodeReleaseDatePlatform.nowEpochMs(),
            checkCancellation = { context.ensureActive() },
        )
    }
    currentCoroutineContext().ensureActive()
    return selected.takeIf { it.isNotEmpty() && input.isCurrent() }
        ?.let { LibraryPickBatch(it, input::isCurrent) }
}
