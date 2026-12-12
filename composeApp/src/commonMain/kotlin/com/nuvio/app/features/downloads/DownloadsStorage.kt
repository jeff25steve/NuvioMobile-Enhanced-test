package com.nuvio.app.features.downloads

internal expect object DownloadsStorage {
    fun loadPayload(profileIndex: Int): String?
    fun savePayload(profileIndex: Int, payload: String)
    fun loadSourceHeaders(profileIndex: Int, downloadId: String): String?
    fun saveSourceHeaders(profileIndex: Int, downloadId: String, payload: String?)
    fun loadOfflineMetadataPayload(): String?
    fun saveOfflineMetadataPayload(payload: String)
    fun getDownloadLocationUri(): String?
    fun setDownloadLocationUri(uri: String?)
    fun clearUnfinishedDownloads()
}

