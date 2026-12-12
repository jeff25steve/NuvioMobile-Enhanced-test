package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Cloud-library adapter for each saved WebDAV connection. Connection ids are profile scoped,
 * so the adapter matches the connection prefix instead of expecting one global provider id.
 */
internal class WebDavCloudLibraryProviderApi : CloudLibraryProviderApi {
    override val provider: DebridProvider = DebridProvider(
        id = "webdav-provider",
        displayName = "WebDAV",
        shortName = "WebDAV",
        visibleInUi = false,
        capabilities = setOf(DebridProviderCapability.CloudLibrary),
    )

    override fun supportsProviderId(providerId: String): Boolean =
        isWebDavProviderId(providerId)

    override fun cachedPlaybackResult(
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult? = null

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
        cloudLibraryListResult {
            val connection = WebDavRepository.connectionForCredential(apiKey)
                ?: throw IllegalStateException("WebDAV connection not found or changed")
            crawl(connection)
        }

    override suspend fun listItems(credential: DebridServiceCredential): Result<List<CloudLibraryItem>> =
        cloudLibraryListResult {
            val connection = WebDavRepository.connectionForCredential(
                providerId = credential.provider.id,
                fingerprint = credential.apiKey,
            ) ?: throw IllegalStateException("WebDAV connection not found or changed")
            crawl(connection)
        }

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        if (!file.playable) return CloudLibraryPlaybackResult.NotPlayable
        val connection = WebDavRepository.connectionForCredential(item.providerId, apiKey)
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        val fileUrl = file.id?.takeIf { it.isNotBlank() }
            ?: return CloudLibraryPlaybackResult.NotPlayable
        val safeUrl = WebDavClient.resolveHref(connection.url, fileUrl)
            ?: return CloudLibraryPlaybackResult.Failed("WebDAV file is outside the configured collection")
        if (safeUrl != fileUrl) {
            return CloudLibraryPlaybackResult.Failed("WebDAV file URL changed during validation")
        }
        return CloudLibraryPlaybackResult.Success(
            url = safeUrl,
            filename = file.name,
            videoSizeBytes = file.sizeBytes,
            headers = connection.authorizationHeader,
        )
    }

    private suspend fun crawl(connection: WebDavConnection): List<CloudLibraryItem> = coroutineScope {
        val permits = Semaphore(MaxConcurrentRequests)
        val items = mutableListOf<CloudLibraryItem>()
        val seenVideos = mutableSetOf<String>()
        var level = listOf(connection.url to 0)
        var requests = 0
        while (level.isNotEmpty() && requests < MaxRequests && seenVideos.size < MaxFiles) {
            val batch = level.take(MaxRequests - requests)
            requests += batch.size
            val listed = batch.map { (folderUrl, depth) ->
                async {
                    permits.withPermit {
                        val entries = try {
                            WebDavClient.list(connection, folderUrl)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            if (depth == 0) throw error else emptyList()
                        }
                        Triple(folderUrl, depth, entries)
                    }
                }
            }.awaitAll()
            val next = mutableListOf<Pair<String, Int>>()
            for ((folderUrl, depth, entries) in listed) {
                val videos = entries.asSequence()
                    .filter { !it.isCollection && it.isVideo() }
                    .filter { seenVideos.size < MaxFiles && seenVideos.add(it.url) }
                    .toList()
                if (depth == 0) {
                    videos.forEach { video -> items += singleFileItem(connection, video) }
                } else if (videos.isNotEmpty()) {
                    items += folderItem(connection, folderUrl, videos)
                }
                if (depth < MaxDepth && seenVideos.size < MaxFiles) {
                    entries.asSequence().filter { it.isCollection }.forEach {
                        next += it.url to depth + 1
                    }
                }
            }
            level = next
        }
        items
    }

    private fun singleFileItem(connection: WebDavConnection, video: WebDavEntry): CloudLibraryItem =
        CloudLibraryItem(
            providerId = connection.providerId,
            providerName = connection.name,
            id = "file:${webDavStableId(video.url)}",
            type = CloudLibraryItemType.File,
            name = video.name,
            sizeBytes = video.sizeBytes,
            files = listOf(video.toCloudLibraryFile()),
        )

    private fun folderItem(
        connection: WebDavConnection,
        folderUrl: String,
        videos: List<WebDavEntry>,
    ): CloudLibraryItem =
        CloudLibraryItem(
            providerId = connection.providerId,
            providerName = connection.name,
            id = "folder:${webDavStableId(folderUrl)}",
            type = CloudLibraryItemType.File,
            name = WebDavClient.percentDecode(folderUrl.substringBefore('?').trimEnd('/').substringAfterLast('/'))
                .ifBlank { connection.name },
            sizeBytes = videos.mapNotNull { it.sizeBytes }.takeIf { it.isNotEmpty() }?.sum(),
            files = videos.sortedBy { it.name.lowercase() }.map { it.toCloudLibraryFile() },
        )

    private fun WebDavEntry.toCloudLibraryFile(): CloudLibraryFile =
        CloudLibraryFile(
            id = url,
            name = name,
            sizeBytes = sizeBytes,
            mimeType = contentType,
            playable = true,
        )

    private fun WebDavEntry.isVideo(): Boolean {
        if (contentType?.startsWith("video/", ignoreCase = true) == true) return true
        return name.substringAfterLast('.', "").lowercase() in VideoExtensions
    }

    private companion object {
        const val MaxDepth = 4
        const val MaxRequests = 400
        const val MaxConcurrentRequests = 6
        const val MaxFiles = 5_000
        val VideoExtensions = setOf(
            "3g2", "3gp", "avi", "divx", "flv", "m2ts", "m4v", "mkv", "mov", "mp4",
            "mpeg", "mpg", "mts", "ogv", "ts", "webm", "wmv",
        )
    }
}

private fun webDavStableId(value: String): String =
    com.nuvio.app.features.profiles.ProfilePinCrypto.sha256Hex(value).take(24)
