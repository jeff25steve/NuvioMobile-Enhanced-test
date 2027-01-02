package com.nuvio.app.features.updater

actual object AppUpdaterPlatform {
    private val backend: AndroidUpdaterBackend = AndroidUpdaterRuntime.backend

    actual val isSupported: Boolean get() = backend.isSupported
    actual val isDebugBuild: Boolean get() = backend.isDebugBuild

    actual fun getSupportedAbis(): List<String> = backend.getSupportedAbis()

    actual fun getIgnoredTag(): String? = backend.getIgnoredTag()

    actual fun setIgnoredTag(tag: String?) = backend.setIgnoredTag(tag)

    actual fun getUpdateChannel(): String? = backend.getUpdateChannel()

    actual fun setUpdateChannel(channel: String) = backend.setUpdateChannel(channel)

    actual fun getWhatsNewCache(): String? = backend.getWhatsNewCache()

    actual fun setWhatsNewCache(payload: String?) = backend.setWhatsNewCache(payload)

    actual fun deleteDownloadedApk(path: String) = backend.deleteDownloadedApk(path)

    actual suspend fun downloadApk(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = backend.downloadApk(assetUrl, assetName, onProgress)

    actual fun canRequestPackageInstalls(): Boolean = backend.canRequestPackageInstalls()

    actual fun openUnknownSourcesSettings() = backend.openUnknownSourcesSettings()

    actual fun installDownloadedApk(path: String): Result<Unit> = backend.installDownloadedApk(path)
}
