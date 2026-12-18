package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.servers.ServerStorage

internal actual object DownloadsStorage {
    private const val payloadKey = "downloads_payload"
    private const val sourceHeadersKey = "download_source_headers"
    private const val offlineMetadataKey = "downloads_offline_metadata"
    private const val downloadLocationUriKey = "download_location_uri"

    actual fun loadPayload(profileIndex: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(payloadKey, profileIndex))

    actual fun savePayload(profileIndex: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            payload,
            forKey = ProfileScopedKey.of(payloadKey, profileIndex),
        )
    }

    actual fun loadSourceHeaders(profileIndex: Int, downloadId: String): String? =
        ServerStorage.read(sourceHeadersStorageKey(profileIndex, downloadId))

    actual fun saveSourceHeaders(profileIndex: Int, downloadId: String, payload: String?) {
        ServerStorage.write(sourceHeadersStorageKey(profileIndex, downloadId), payload)
    }

    private fun sourceHeadersStorageKey(profileIndex: Int, downloadId: String): String =
        ProfileScopedKey.of("$sourceHeadersKey:$downloadId", profileIndex)

    actual fun loadOfflineMetadataPayload(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(offlineMetadataKey))

    actual fun saveOfflineMetadataPayload(payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = ProfileScopedKey.of(offlineMetadataKey))
    }

    actual fun getDownloadLocationUri(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(downloadLocationUriKey))

    actual fun setDownloadLocationUri(uri: String?) {
        if (uri == null) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(ProfileScopedKey.of(downloadLocationUriKey))
        } else {
            NSUserDefaults.standardUserDefaults.setObject(uri, forKey = ProfileScopedKey.of(downloadLocationUriKey))
        }
    }

    actual fun clearUnfinishedDownloads() {
        (1..MAX_PROFILES).forEach { profileId ->
            val storedPayload = loadPayload(profileId) ?: return@forEach
            val payload = DownloadsCodec.migrateLegacyDownloadSources(storedPayload) { downloadId, source ->
                saveSourceHeaders(profileId, downloadId, source)
            }
            if (payload != storedPayload) savePayload(profileId, payload)
            val items = DownloadsCodec.decodePayload(payload).items
            val unfinished = items.filter { it.status != DownloadStatus.Completed }
            unfinished.forEach { item ->
                saveSourceHeaders(profileId, item.id, null)
                DownloadsPlatformDownloader.removePartialFile(item.id, item.fileName)
            }
            items.filter { it.status == DownloadStatus.Completed }.forEach { item ->
                val existing = loadSourceHeaders(profileId, item.id)
                val completed = DownloadsCodec.completedSourcePayload(existing)
                if (completed != existing) saveSourceHeaders(profileId, item.id, completed)
            }
            savePayload(
                profileId,
                DownloadsCodec.encodePayload(items.filter { it.status == DownloadStatus.Completed }),
            )
        }
    }
}
