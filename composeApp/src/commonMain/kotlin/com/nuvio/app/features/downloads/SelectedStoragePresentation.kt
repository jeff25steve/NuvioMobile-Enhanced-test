package com.nuvio.app.features.downloads

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * A device-level observation request, not a document grant. Identity changes
 * when the selected location changes, including A -> B -> A.
 */
internal class DownloadStorageLocationRequest(val locationUri: String?)

internal data class SelectedVolumeStorage(
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
) {
    val usedFraction: Float get() = (usedBytes.toDouble() / totalBytes.toDouble()).toFloat()
    val freeFraction: Float get() = (freeBytes.toDouble() / totalBytes.toDouble()).toFloat()
}

internal data class SelectedStoragePresentation(
    val recordedDownloadsBytes: Long?,
    val volume: SelectedVolumeStorage?,
)

/** Recorded downloads can span locations; never attribute them to the sampled volume. */
internal fun selectedStoragePresentation(
    recordedDownloadsBytes: Long,
    stats: DeviceStorageStats?,
): SelectedStoragePresentation {
    val volume = stats?.takeIf { it.totalBytes > 0 && it.freeBytes in 0L..it.totalBytes }?.let {
        SelectedVolumeStorage(it.totalBytes, it.totalBytes - it.freeBytes, it.freeBytes)
    }
    return SelectedStoragePresentation(recordedDownloadsBytes.takeIf { it >= 0L }, volume)
}

/** A non-cooperative platform sample must not publish after selection or caller cancellation. */
internal suspend fun readCurrentSelectedStorageStats(
    request: DownloadStorageLocationRequest,
    isCurrent: (DownloadStorageLocationRequest) -> Boolean,
    read: suspend (String?) -> DeviceStorageStats,
): DeviceStorageStats? {
    if (!isCurrent(request)) return null
    val observed = read(request.locationUri)
    currentCoroutineContext().ensureActive()
    return observed.takeIf { isCurrent(request) }
}
