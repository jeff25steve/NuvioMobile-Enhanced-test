package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.servers.ServerStorage

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"
    private const val offlineMetadataKey = "downloads_offline_metadata"
    private const val downloadLocationUriKey = "download_location_uri"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        preferences = appContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        ServerStorage.initialize(appContext)
    }

    actual fun loadPayload(profileIndex: Int): String? {
        val prefs = preferences ?: return null
        val key = ProfileScopedKey.of(payloadKey, profileIndex)
        return migrateLegacyDownloadsPayload(
            securePayload = ServerStorage.read(key),
            legacyPayload = prefs.getString(key, null),
            writeSecure = { ServerStorage.write(key, it) },
            removeLegacy = { prefs.edit().remove(key).commit() },
        )
    }

    actual fun savePayload(profileIndex: Int, payload: String) {
        val prefs = preferences ?: return
        val key = ProfileScopedKey.of(payloadKey, profileIndex)
        ServerStorage.write(key, payload)
        check(prefs.edit().remove(key).commit()) {
            "Unable to remove legacy plaintext download payload"
        }
    }

    actual fun loadOfflineMetadataPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(offlineMetadataKey), null)

    actual fun saveOfflineMetadataPayload(payload: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of(offlineMetadataKey), payload)?.apply()
    }

    actual fun getDownloadLocationUri(): String? =
        preferences?.getString(ProfileScopedKey.of(downloadLocationUriKey), null)

    actual fun setDownloadLocationUri(uri: String?) {
        preferences
            ?.edit()
            ?.run {
                if (uri == null) {
                    remove(ProfileScopedKey.of(downloadLocationUriKey))
                } else {
                    putString(ProfileScopedKey.of(downloadLocationUriKey), uri)
                }
            }
            ?.apply()
    }

    actual fun clearUnfinishedDownloads() {
        val prefs = preferences ?: return
        (1..MAX_PROFILES).forEach { profileId ->
            val payload = loadPayload(profileId) ?: return@forEach
            val items = DownloadsCodec.decodePayload(payload).items
            val unfinished = items.filter { it.status != DownloadStatus.Completed }
            unfinished.forEach { DownloadsPlatformDownloader.removePartialFile(it.id, it.fileName) }
            savePayload(
                profileId,
                DownloadsCodec.encodePayload(items.filter { it.status == DownloadStatus.Completed }),
            )
        }
    }
}
