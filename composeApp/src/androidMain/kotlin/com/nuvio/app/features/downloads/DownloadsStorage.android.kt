package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.servers.ServerStorage

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"
    private const val sourceHeadersKey = "download_source_headers"
    private const val offlineMetadataKey = "downloads_offline_metadata"
    private const val downloadLocationUriKey = "download_location_uri"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        preferences = appContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        ServerStorage.initialize(appContext)
    }

    actual fun loadPayload(profileIndex: Int): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey, profileIndex), null)

    actual fun savePayload(profileIndex: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey, profileIndex), payload)
            ?.apply()
    }

    actual fun loadSourceHeaders(profileIndex: Int, downloadId: String): String? =
        ServerStorage.read(sourceHeadersStorageKey(profileIndex, downloadId))

    actual fun saveSourceHeaders(profileIndex: Int, downloadId: String, payload: String?) {
        ServerStorage.write(sourceHeadersStorageKey(profileIndex, downloadId), payload)
    }

    private fun sourceHeadersStorageKey(profileIndex: Int, downloadId: String): String =
        ProfileScopedKey.of("$sourceHeadersKey:$downloadId", profileIndex)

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
            val storedPayload = loadPayload(profileId) ?: return@forEach
            val payload = DownloadsCodec.migrateLegacyDownloadSources(storedPayload) { downloadId, source ->
                saveSourceHeaders(profileId, downloadId, source)
            }
            if (payload != storedPayload) savePayload(profileId, payload)
            val items = DownloadsCodec.decodePayload(payload).items
            val unfinished = items.filter { it.status != DownloadStatus.Completed }
            unfinished.forEach { item -> saveSourceHeaders(profileId, item.id, null) }
            items.filter { it.status == DownloadStatus.Completed }.forEach { item ->
                val key = ProfileScopedKey.of("download_source_headers:${item.id}", profileId)
                val existing = ServerStorage.read(key)
                val completed = DownloadsCodec.completedSourcePayload(existing)
                if (completed != existing) ServerStorage.write(key, completed)
            }
            unfinished.forEach { DownloadsPlatformDownloader.removePartialFile(it.id, it.fileName) }
            savePayload(
                profileId,
                DownloadsCodec.encodePayload(items.filter { it.status == DownloadStatus.Completed }),
            )
        }
    }
}
