package com.nuvio.app.features.updater

import android.content.Context

import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_not_available
import org.jetbrains.compose.resources.getString

internal object FlavorUpdaterBackend : AndroidUpdaterBackend {
    override fun initialize(context: Context) = AndroidAppUpdaterPlatform.initialize(context)

    override val isSupported: Boolean = false
    override val isDebugBuild: Boolean = false

    override fun getSupportedAbis(): List<String> = emptyList()

    override fun getIgnoredTag(): String? = null

    override fun setIgnoredTag(tag: String?) = Unit

    override fun getUpdateChannel(): String? = null

    override fun setUpdateChannel(channel: String) = Unit

    override fun getWhatsNewCache(): String? = AndroidAppUpdaterPlatform.getWhatsNewCache()

    override fun setWhatsNewCache(payload: String?) {
        AndroidAppUpdaterPlatform.setWhatsNewCache(payload)
    }

    override fun deleteDownloadedApk(path: String) = Unit

    override suspend fun downloadApk(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = Result.failure(IllegalStateException(getString(Res.string.updates_not_available)))

    override fun canRequestPackageInstalls(): Boolean = false

    override fun openUnknownSourcesSettings() = Unit

    override fun installDownloadedApk(path: String): Result<Unit> =
        Result.failure(IllegalStateException(runBlocking { getString(Res.string.updates_not_available) }))
}
