package com.nuvio.app.features.library

// Baseline adapter for the former inline onSeriesProgress callback, prior to extraction.
internal inline fun LibraryReleaseCalendarCacheState.withSeriesProgress(
    progress: LibraryCalendarSeriesProgress,
    targetMonthKeys: Set<String>,
    isCurrent: () -> Boolean,
): LibraryReleaseCalendarCacheState =
    if (isCurrent()) copy(events = mergeLibraryCalendarSeriesProgress(events, progress, targetMonthKeys)) else this
