package com.nuvio.app.features.downloads

internal expect object DownloadsStorage {
    fun loadPayload(profileIndex: Int): String?
    fun savePayload(profileIndex: Int, payload: String)
    fun loadOfflineMetadataPayload(): String?
    fun saveOfflineMetadataPayload(payload: String)
    fun getDownloadLocationUri(): String?
    fun setDownloadLocationUri(uri: String?)
    fun clearUnfinishedDownloads()
}


/**
 * Migrates download metadata that may contain authenticated source headers into the secure
 * credential store. Plaintext is removed only after the secure write has completed.
 */
internal fun migrateLegacyDownloadsPayload(
    securePayload: String?,
    legacyPayload: String?,
    writeSecure: (String) -> Unit,
    removeLegacy: () -> Boolean,
): String? {
    if (securePayload != null) {
        if (legacyPayload != null) {
            check(removeLegacy()) { "Unable to remove legacy plaintext download payload" }
        }
        return securePayload
    }
    if (legacyPayload == null) return null
    writeSecure(legacyPayload)
    check(removeLegacy()) { "Unable to remove legacy plaintext download payload" }
    return legacyPayload
}
