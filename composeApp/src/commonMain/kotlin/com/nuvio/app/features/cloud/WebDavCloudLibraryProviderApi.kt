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

    internal suspend fun listItemsOwned(
        credential: DebridServiceCredential,
        owner: CloudOwnerOperation,
        canContinue: () -> Boolean,
    ): Result<List<CloudLibraryItem>> = cloudLibraryListResult {
        if (!canContinue()) return@cloudLibraryListResult emptyList()
        val connection = WebDavRepository.connectionForCredential(owner, credential.provider.id, credential.apiKey)
            ?: throw IllegalStateException("WebDAV connection not found or changed")
        crawl(connection, canContinue)
    }

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        if (!file.playable) return CloudLibraryPlaybackResult.NotPlayable
        val connection = WebDavRepository.connectionForCredential(item.providerId, apiKey)
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        return resolveConnection(connection, file)
    }

    internal suspend fun resolvePlaybackOwned(
        credential: DebridServiceCredential,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
        owner: CloudOwnerOperation,
        canContinue: () -> Boolean,
    ): CloudLibraryPlaybackResult {
        if (credential.provider.id != item.providerId || !file.playable || !canContinue()) {
            return CloudLibraryPlaybackResult.NotPlayable
        }
        val connection = WebDavRepository.connectionForCredential(owner, item.providerId, credential.apiKey)
            ?: return CloudLibraryPlaybackResult.MissingCredentials
        if (!canContinue()) return CloudLibraryPlaybackResult.NotPlayable
        return resolveConnection(connection, file)
    }

    private fun resolveConnection(connection: WebDavConnection, file: CloudLibraryFile): CloudLibraryPlaybackResult {
        if (!webDavCredentialsAllowed(connection)) {
            return CloudLibraryPlaybackResult.Failed("WebDAV credentials require an HTTPS connection")
        }
        val storedFileId = file.id?.takeIf { it.isNotBlank() }
            ?: return CloudLibraryPlaybackResult.NotPlayable
        // New cache entries store only a validated path. Older entries may still contain an
        // absolute href; normalize both forms before comparing the resource identity.
        val filePath = WebDavClient.filePathId(connection, storedFileId)
            ?: return CloudLibraryPlaybackResult.Failed("WebDAV file is outside the configured collection")
        // A fresh PROPFIND href can contain an expiring query token. Keep it transient in memory
        // for this playback request, while CloudLibraryCache deliberately persists only file.id.
        val playbackCandidate = file.playbackUrl?.takeIf { it.isNotBlank() } ?: storedFileId
        val safeUrl = WebDavClient.resolveHref(connection.url, playbackCandidate)
            ?: WebDavClient.resolveHref(connection.url, filePath)
            ?: return CloudLibraryPlaybackResult.Failed("WebDAV file is outside the configured collection")
        val validatedPath = WebDavClient.filePathId(connection, safeUrl)
            ?: return CloudLibraryPlaybackResult.Failed("WebDAV file path is invalid")
        if (validatedPath != filePath) {
            return CloudLibraryPlaybackResult.Failed("WebDAV file path changed during validation")
        }
        return CloudLibraryPlaybackResult.Success(
            url = safeUrl,
            filename = file.name,
            videoSizeBytes = file.sizeBytes,
            headers = connection.authorizationHeader,
        )
    }

    private suspend fun crawl(
        connection: WebDavConnection,
        canContinue: () -> Boolean = { true },
    ): List<CloudLibraryItem> = coroutineScope {
        val permits = Semaphore(MaxConcurrentRequests)
        val items = mutableListOf<CloudLibraryItem>()
        val seenVideos = mutableSetOf<String>()
        var level = listOf(connection.url to 0)
        var requests = 0
        while (level.isNotEmpty() && requests < MaxRequests && seenVideos.size < MaxFiles && canContinue()) {
            val batch = level.take(MaxRequests - requests)
            requests += batch.size
            val listed = batch.map { (folderUrl, depth) ->
                async {
                    permits.withPermit {
                        if (!canContinue()) return@withPermit Triple(folderUrl, depth, emptyList<WebDavEntry>())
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
                    videos.mapNotNull { video -> singleFileItem(connection, video) }
                        .forEach(items::add)
                } else if (videos.isNotEmpty()) {
                    folderItem(connection, folderUrl, videos)?.let(items::add)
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

    private fun singleFileItem(connection: WebDavConnection, video: WebDavEntry): CloudLibraryItem? {
        val file = video.toCloudLibraryFile(connection) ?: return null
        val filePath = file.id ?: return null
        return CloudLibraryItem(
            providerId = connection.providerId,
            providerName = connection.name,
            id = "file:${webDavStableId(filePath)}",
            type = CloudLibraryItemType.File,
            name = video.name,
            sizeBytes = video.sizeBytes,
            files = listOf(file),
        )
    }

    private fun folderItem(
        connection: WebDavConnection,
        folderUrl: String,
        videos: List<WebDavEntry>,
    ): CloudLibraryItem? {
        val folderPath = WebDavClient.filePathId(connection, folderUrl) ?: return null
        val files = videos.mapNotNull { it.toCloudLibraryFile(connection) }
        if (files.isEmpty()) return null
        return CloudLibraryItem(
            providerId = connection.providerId,
            providerName = connection.name,
            id = "folder:${webDavStableId(folderPath)}",
            type = CloudLibraryItemType.File,
            name = WebDavClient.percentDecode(folderPath.trimEnd('/').substringAfterLast('/'))
                .ifBlank { connection.name },
            sizeBytes = videos.mapNotNull { it.sizeBytes }.takeIf { it.isNotEmpty() }?.sum(),
            files = files.sortedBy { it.name.lowercase() },
        )
    }

    private fun WebDavEntry.toCloudLibraryFile(connection: WebDavConnection): CloudLibraryFile? {
        // Persist only the validated path; signed href query parameters are transient.
        val path = WebDavClient.filePathId(connection, url) ?: return null
        return CloudLibraryFile(
            id = path,
            name = name,
            sizeBytes = sizeBytes,
            mimeType = contentType,
            // Not serialized by CloudLibraryCache: only used while this refresh remains in memory.
            playbackUrl = url,
            playable = true,
        )
    }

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
