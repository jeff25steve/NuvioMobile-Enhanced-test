package com.nuvio.app.features.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** A profile replacement cannot keep an earlier composition's offline title/card memo. */
@Composable
internal fun rememberDownloadedLibraryProjectionCache(
    profileIndex: Int?,
    profileId: String?,
    userId: String?,
    ownerRevision: Long,
): DownloadedLibraryProjectionCache = remember(profileIndex, profileId, userId, ownerRevision) {
    DownloadedLibraryProjectionCache()
}
