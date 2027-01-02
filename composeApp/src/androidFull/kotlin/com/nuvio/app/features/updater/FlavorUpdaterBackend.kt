package com.nuvio.app.features.updater

import android.content.Context

internal object FlavorUpdaterBackend : AndroidUpdaterBackend {
    override fun initialize(context: Context) = AndroidAppUpdaterPlatform.initialize(context)

    override val isSupported: Boolean = true
    override val isDebugBuild: Boolean
        get() = AndroidAppUpdaterPlatform.isDebugBuild()

    override fun getSupportedAbis(): List<String> = AndroidAppUpdaterPlatform.getSupportedAbis()

    override fun getIgnoredTag(): String? = AndroidAppUpdaterPlatform.getIgnoredTag()

    override fun setIgnoredTag(tag: String?) {
        AndroidAppUpdaterPlatform.setIgnoredTag(tag)
    }

    override fun getUpdateChannel(): String? = AndroidAppUpdaterPlatform.getUpdateChannel()

    override fun setUpdateChannel(channel: String) {
        AndroidAppUpdaterPlatform.setUpdateChannel(channel)
    }

    override fun getWhatsNewCache(): String? = AndroidAppUpdaterPlatform.getWhatsNewCache()

    override fun setWhatsNewCache(payload: String?) {
        AndroidAppUpdaterPlatform.setWhatsNewCache(payload)
    }

    override fun deleteDownloadedApk(path: String) {
        AndroidAppUpdaterPlatform.deleteDownloadedApk(path)
    }

    override suspend fun downloadApk(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = AndroidAppUpdaterPlatform.downloadApk(assetUrl, assetName, onProgress)

    override fun canRequestPackageInstalls(): Boolean = AndroidAppUpdaterPlatform.canRequestPackageInstalls()

    override fun openUnknownSourcesSettings() {
        AndroidAppUpdaterPlatform.openUnknownSourcesSettings()
    }

    override fun installDownloadedApk(path: String): Result<Unit> = AndroidAppUpdaterPlatform.installDownloadedApk(path)
}
