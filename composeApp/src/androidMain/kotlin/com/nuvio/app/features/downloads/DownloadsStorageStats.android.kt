package com.nuvio.app.features.downloads

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import java.io.File

actual object DownloadsStoragePlatform {
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    private var appContext: Context? = null
    fun initialize(context: Context) { appContext = context.applicationContext }

    actual fun getDeviceStorageStats(): DeviceStorageStats {
        if (appContext == null) return DeviceStorageStats(0L, 0L)
        DownloadsSettingsRepository.ensureLoaded()
        return getDeviceStorageStats(DownloadsSettingsRepository.downloadLocationUri.value)
    }

    actual fun getDeviceStorageStats(locationUri: String?): DeviceStorageStats {
        val context = appContext ?: return DeviceStorageStats(0L, 0L)
        val directory = if (locationUri.isNullOrBlank()) context.filesDir else customLocationVolume(context, locationUri)
        directory ?: return DeviceStorageStats(0L, 0L)
        return runCatching {
            val stat = StatFs(directory.path)
            DeviceStorageStats(
                totalBytes = stat.totalBytes.coerceAtLeast(0L),
                freeBytes = stat.availableBytes.coerceAtLeast(0L),
            )
        }.getOrElse { DeviceStorageStats(0L, 0L) }
    }

    private fun customLocationVolume(context: Context, location: String): File? = runCatching {
        val treeUri = Uri.parse(location)
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY || !DocumentsContract.isTreeUri(treeUri)) {
            return@runCatching null
        }
        val documentId = DocumentsContract.getTreeDocumentId(treeUri)
        val volumeId = externalStorageVolumeId(documentId) ?: return@runCatching null
        if (volumeId.equals("primary", ignoreCase = true)) {
            val state = Environment.getExternalStorageState()
            if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) {
                return@runCatching null
            }
            return@runCatching Environment.getExternalStorageDirectory()
        }

        val volume = context.getSystemService(StorageManager::class.java)
            ?.storageVolumes
            ?.firstOrNull { it.uuid.equals(volumeId, ignoreCase = true) }
            ?: return@runCatching null
        if (volume.state != Environment.MEDIA_MOUNTED && volume.state != Environment.MEDIA_MOUNTED_READ_ONLY) {
            return@runCatching null
        }

        // StorageVolume.getDirectory() is public from API 30. Older releases mount
        // external volumes under /storage/<volume UUID>; treat that path as best-effort.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            volume.directory
        } else {
            File("/storage/$volumeId").takeIf { it.exists() }
        }
    }.getOrNull()
}

/** Extracts and validates the volume component of an ExternalStorageProvider tree document ID. */
internal fun externalStorageVolumeId(documentId: String): String? {
    val separator = documentId.indexOf(':')
    if (separator <= 0) return null
    val volumeId = documentId.substring(0, separator)
    return volumeId.takeIf(EXTERNAL_STORAGE_VOLUME_ID_PATTERN::matches)
}

private val EXTERNAL_STORAGE_VOLUME_ID_PATTERN = Regex("[A-Za-z0-9_-]+")
