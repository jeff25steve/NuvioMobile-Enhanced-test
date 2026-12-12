package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlinx.coroutines.CancellationException

/**
 * Convert recoverable provider errors into Result while preserving coroutine cancellation.
 * A cancelled request is control flow, not a provider failure to display in the UI.
 */
internal suspend fun <T> cloudLibraryListResult(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

internal interface CloudLibraryProviderApi {
    val provider: DebridProvider

    /** Supports connection-scoped providers whose ids are not in the static provider catalogue. */
    fun supportsProviderId(providerId: String): Boolean =
        provider.id.equals(providerId, ignoreCase = true)

    /** Cached URLs are reusable unless the provider must re-attach per-request headers. */
    fun cachedPlaybackResult(item: CloudLibraryItem, file: CloudLibraryFile): CloudLibraryPlaybackResult? {
        val url = file.playbackUrl?.takeIf { it.isNotBlank() } ?: return null
        return CloudLibraryPlaybackResult.Success(
            url = url,
            filename = file.name.takeIf { it.isNotBlank() },
            videoSizeBytes = file.sizeBytes,
        )
    }

    suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>>

    /** Passes the connection identity for providers with multiple saved connections. */
    suspend fun listItems(credential: DebridServiceCredential): Result<List<CloudLibraryItem>> =
        listItems(credential.apiKey)

    suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult
}

internal object CloudLibraryProviderApis {
    private val registered = listOf(
        TorboxCloudLibraryProviderApi(),
        PremiumizeCloudLibraryProviderApi(),
        WebDavCloudLibraryProviderApi(),
    )

    fun all(): List<CloudLibraryProviderApi> = registered

    fun apiFor(providerId: String?): CloudLibraryProviderApi? {
        val normalized = providerId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return registered.firstOrNull { it.supportsProviderId(normalized) }
    }
}
