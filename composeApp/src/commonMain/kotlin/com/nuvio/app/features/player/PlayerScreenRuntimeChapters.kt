package com.nuvio.app.features.player

/**
 * Reads the chapters once per source, when it has loaded: libmpv lists them itself, ExoPlayer
 * reads them from the file (when allowed), so a rebuffer must not read them again. They always
 * feed skip intro, and reach the chapter UI only while "Show Chapters" is on, on either engine.
 */
internal suspend fun PlayerScreenRuntime.loadChaptersIfNeeded() {
    val controller = playerController ?: return
    val sourceUrl = activeSourceUrl
    val playbackKey = activePlaybackKey
    if (!isControllerOnActivePlayback() || playbackSnapshotKey != playbackKey ||
        chaptersLoadedForSourceUrl == sourceUrl
    ) return
    val loaded = controller.getChapters()
    if (activeSourceUrl != sourceUrl || playerController !== controller ||
        !isControllerOnActivePlayback() || playbackSnapshotKey != playbackKey
    ) return
    val currentChapters = chooseChapterReadResult(
        requested = playbackKey,
        current = activePlaybackKey,
        loaded = loaded,
        snapshotKey = playbackSnapshotKey,
        snapshotChapters = playbackSnapshot.chapters,
        knownOwner = skipDetectionChaptersPlaybackKey,
        knownChapters = skipDetectionChapters,
    ) ?: return
    chaptersLoadedForSourceUrl = sourceUrl
    chapters = if (playerSettingsUiState.androidExoChaptersEnabled) currentChapters else emptyList()
    onChaptersLoaded(currentChapters)
}

internal fun PlayerScreenRuntime.clearChaptersIfDisabled() {
    if (playerSettingsUiState.androidExoChaptersEnabled) return
    chapters = emptyList()
    chaptersLoadedForSourceUrl = null
    showChaptersPanel = false
}

internal fun PlayerScreenRuntime.openChaptersPanel() {
    if (chapters.isEmpty()) return
    showChaptersPanel = true
    showDiscTitlesPanel = false
    showSourcesPanel = false
    showEpisodesPanel = false
    showQualityPanel = false
    showSpeedPanel = false
    showLiveChannelsPanel = false
    controlsVisible = false
}

internal fun PlayerScreenRuntime.selectChapter(index: Int) {
    val chapter = chapters.getOrNull(index) ?: return
    showChaptersPanel = false
    lastManualSkipSeekPositions = playbackSnapshot.positionMs to chapter.startMs
    finishTimelineScrub(chapter.startMs)
    playerController?.seekTo(chapter.startMs)
    scheduleProgressSyncAfterSeek()
    controlsVisible = true
}

/**
 * Fork: engines that do not implement getChapters (iOS mpv) or read them asynchronously publish
 * chapters on the playback snapshot instead; use those for skip detection and, when "Show
 * Chapters" is on, for the chapter UI.
 */
internal fun PlayerScreenRuntime.adoptSnapshotChaptersIfNeeded() {
    if (playbackSnapshotKey != activePlaybackKey) return
    val fromSnapshot = PlayerChapters.normalize(playbackSnapshot.chapters)
    if (fromSnapshot.isEmpty()) return
    val hasCurrentDetection = skipDetectionChaptersPlaybackKey == activePlaybackKey &&
        skipDetectionChapters.isNotEmpty()
    if (!hasCurrentDetection) onChaptersLoaded(fromSnapshot)
    if (playerSettingsUiState.androidExoChaptersEnabled && (chapters.isEmpty() || !hasCurrentDetection)) {
        chapters = skipDetectionChapters
    }
}

/**
 * Store raw chapters for skip detection (independent of UI list) and compute intervals.
 */
private fun PlayerScreenRuntime.onChaptersLoaded(chapters: List<PlayerChapter>) {
    skipDetectionChapters = chapters
    skipDetectionChaptersPlaybackKey = activePlaybackKey.takeIf { chapters.isNotEmpty() }
    skipChaptersComputedForDuration = 0L
    if (playerSettingsUiState.skipIntroEnabled) {
        tryComputeChapterSkipIntervals()
    }
}

private fun PlayerScreenRuntime.tryComputeChapterSkipIntervals(): Boolean {
    val chapters = skipDetectionChapters.takeIf { it.size >= 2 } ?: return false
    val durationMs = playbackSnapshot.durationMs.takeIf { it > 0L } ?: return false
    if (skipChaptersComputedForDuration == durationMs) return false
    skipChaptersComputedForDuration = durationMs
    chapterSkipIntervals = ChapterSkipIntervals.fromChapters(chapters, durationMs)
    recomputeMergedSkipIntervals()
    return true
}

/**
 * Called from the playback tick. Retries once duration is known, then stops.
 */
internal fun PlayerScreenRuntime.recomputeChapterSkipIntervalsIfNeeded() {
    if (!playerSettingsUiState.skipIntroEnabled) return
    if (skipChaptersComputedForDuration > 0L) return
    tryComputeChapterSkipIntervals()
}

internal fun PlayerScreenRuntime.clearChapterSkipState() {
    skipDetectionChapters = emptyList()
    skipDetectionChaptersPlaybackKey = null
    chapterSkipIntervals = emptyList()
    skipChaptersComputedForDuration = 0L
}

/**
 * Settings/network metadata refresh must discard derived intervals, not a valid chapter list
 * that the same playback has already read. A new source owner can never inherit old raw chapters.
 */
internal fun PlayerScreenRuntime.refreshChapterDetectionForMetadata() {
    val raw = ownedChapterDetectionInput(
        current = activePlaybackKey,
        snapshotKey = playbackSnapshotKey,
        knownOwner = skipDetectionChaptersPlaybackKey,
        knownChapters = skipDetectionChapters,
        snapshotChapters = playbackSnapshot.chapters,
    )
    clearChapterSkipState()
    if (raw.isNotEmpty()) onChaptersLoaded(raw)
}

/** Recompute the merged skipIntervals from chapters (priority) + API (gap-fill). */
internal fun PlayerScreenRuntime.recomputeMergedSkipIntervals() {
    val isMovie = (contentType ?: parentMetaType).equals("movie", ignoreCase = true)
    skipIntervals = mergeSkipIntervals(apiSkipIntervals, chapterSkipIntervals, isMovie = isMovie)
}

/**
 * Native controllers still take precedence. ExoPlayer publishes its chapter probe through
 * snapshots instead, so an empty controller result must not discard that exact owner's data.
 */
internal fun chooseChapterReadResult(
    requested: PlaybackKey,
    current: PlaybackKey,
    loaded: List<PlayerChapter>,
    snapshotKey: PlaybackKey?,
    snapshotChapters: List<PlayerChapter>,
    knownOwner: PlaybackKey? = null,
    knownChapters: List<PlayerChapter> = emptyList(),
): List<PlayerChapter>? {
    if (requested != current) return null
    val normalized = PlayerChapters.normalize(loaded)
    if (normalized.isNotEmpty()) return normalized
    return ownedChapterDetectionInput(current, snapshotKey, knownOwner, knownChapters, snapshotChapters)
}

/** Reuse only raw chapters associated with this exact accepted playback, including native input. */
internal fun ownedChapterDetectionInput(
    current: PlaybackKey,
    snapshotKey: PlaybackKey?,
    knownOwner: PlaybackKey?,
    knownChapters: List<PlayerChapter>,
    snapshotChapters: List<PlayerChapter>,
): List<PlayerChapter> {
    if (snapshotKey != current) return emptyList()
    if (knownOwner == current && knownChapters.isNotEmpty()) return knownChapters
    return PlayerChapters.normalize(snapshotChapters)
}
