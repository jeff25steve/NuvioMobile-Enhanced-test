package com.nuvio.app.features.downloads

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSFileSystemSize
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSNumber

actual object DownloadsStoragePlatform {
    actual fun getDeviceStorageStats(): DeviceStorageStats = getDeviceStorageStats(null)

    @OptIn(ExperimentalForeignApi::class)
    actual fun getDeviceStorageStats(locationUri: String?): DeviceStorageStats {
        // An arbitrary external destination cannot be attributed to the app home volume.
        if (!locationUri.isNullOrBlank()) return DeviceStorageStats(0L, 0L)
        return runCatching {
            val fileManager = NSFileManager.defaultManager
            val attrs = fileManager.attributesOfFileSystemForPath(NSHomeDirectory(), null)
            val total = (attrs?.get(NSFileSystemSize) as? NSNumber)?.longLongValue ?: 0L
            val free = (attrs?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: 0L
            DeviceStorageStats(
                totalBytes = total.coerceAtLeast(0L),
                freeBytes = free.coerceAtLeast(0L),
            )
        }.getOrElse {
            DeviceStorageStats(totalBytes = 0L, freeBytes = 0L)
        }
    }
}
