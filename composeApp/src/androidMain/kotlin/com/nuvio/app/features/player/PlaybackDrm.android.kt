@file:androidx.annotation.OptIn(UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import okhttp3.OkHttpClient
import java.net.URI

internal fun PlaybackDrm.exoDrmSessionManagerProvider(
    sourceUrl: String,
    requestHeaders: Map<String, String>,
): DrmSessionManagerProvider? {
    val uuid = when (scheme) {
        PlaybackDrmScheme.ClearKey -> C.CLEARKEY_UUID
        PlaybackDrmScheme.Widevine -> C.WIDEVINE_UUID
    }
    val callback: MediaDrmCallback = if (hasLocalClearKeys) {
        LocalMediaDrmCallback(clearKeyLicenseJson().encodeToByteArray())
    } else {
        val url = licenseUrl ?: return null
        if (!isSafeDrmLicenseUrl(url)) return null
        val httpClient = createDrmLicenseHttpClient(
            sourceUrl = sourceUrl,
            licenseUrl = url,
            requestHeaders = requestHeaders,
        )
        val dataSourceFactory = OkHttpDataSource.Factory(httpClient)
        HttpMediaDrmCallback(url, dataSourceFactory).apply {
            licenseHeaders.forEach { (name, value) -> setKeyRequestProperty(name, value) }
        }
    }
    val manager = DefaultDrmSessionManager.Builder()
        .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
        .build(callback)
    return DrmSessionManagerProvider { manager }
}

internal fun createDrmLicenseHttpClient(
    sourceUrl: String,
    licenseUrl: String,
    requestHeaders: Map<String, String>,
): OkHttpClient {
    val safeSourceHeaders = requestHeaders.takeIf {
        isSafeDrmLicenseUrl(licenseUrl) && hasSameHttpOrigin(sourceUrl, licenseUrl)
    }.orEmpty()
    return OkHttpClient.Builder()
        // License redirects can move credentials to another endpoint. Require the exact
        // configured license URL and fail closed on every 3xx response.
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
            safeSourceHeaders.forEach { (name, value) ->
                // Explicit Kodi license headers always take precedence over stream headers.
                if (chain.request().header(name) == null) request.header(name, value)
            }
            chain.proceed(request.build())
        }
        .build()
}

internal fun isSafeDrmLicenseUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.rawUserInfo == null &&
        uri.rawFragment == null
}.getOrDefault(false)

internal fun hasSameHttpOrigin(firstUrl: String, secondUrl: String): Boolean = runCatching {
    val first = URI(firstUrl)
    val second = URI(secondUrl)
    val firstScheme = first.scheme?.lowercase() ?: return@runCatching false
    val secondScheme = second.scheme?.lowercase() ?: return@runCatching false
    val firstHost = first.host ?: return@runCatching false
    val secondHost = second.host ?: return@runCatching false
    firstScheme in setOf("http", "https") &&
        firstScheme == secondScheme &&
        firstHost.equals(secondHost, ignoreCase = true) &&
        effectiveHttpPort(first) == effectiveHttpPort(second)
}.getOrDefault(false)

private fun effectiveHttpPort(uri: URI): Int =
    if (uri.port >= 0) uri.port
    else when (uri.scheme?.lowercase()) {
        "http" -> 80
        "https" -> 443
        else -> -1
    }
