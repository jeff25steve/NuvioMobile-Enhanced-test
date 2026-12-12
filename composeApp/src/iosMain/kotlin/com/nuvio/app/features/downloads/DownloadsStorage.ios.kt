package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.servers.ServerStorage

internal actual object DownloadsStorage {
    private const val payloadKey = "downloads_payload"
    private const val offlineMetadataKey = "downloads_offline_metadata"
    private const val downloadLocationUriKey = "download_location_uri"

    actual fun loadPayload(profileIndex: Int): String? {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = ProfileScopedKey.of(payloadKey, profileIndex)
        return migrateLegacyDownloadsPayload(
            securePayload = ServerStorage.read(key),
            legacyPayload = defaults.stringForKey(key),
            writeSecure = { ServerStorage.write(key, it) },
            removeLegacy = {
                defaults.removeObjectForKey(key)
                true
            },
        )
    }

    actual fun savePayload(profileIndex: Int, payload: String) {
        val key = ProfileScopedKey.of(payloadKey, profileIndex)
        ServerStorage.write(key, payload)
        NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
    }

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
        val defaults = NSUserDefaults.standardUserDefaults
        (1..MAX_PROFILES).forEach { profileId ->
            val payload = loadPayload(profileId) ?: return@forEach
            val items = DownloadsCodec.decodePayload(payload).items
            items.filter { it.status != DownloadStatus.Completed }
                .forEach { DownloadsPlatformDownloader.removePartialFile(it.id, it.fileName) }
            savePayload(
                profileId,
                DownloadsCodec.encodePayload(items.filter { it.status == DownloadStatus.Completed }),
            )
        }
    }
}
