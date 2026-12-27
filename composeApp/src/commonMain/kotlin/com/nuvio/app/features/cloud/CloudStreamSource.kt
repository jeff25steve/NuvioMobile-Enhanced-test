package com.nuvio.app.features.cloud

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

const val CLOUD_ADDON_ID = "nuvio-cloud"

object CloudStreamSource {
    private val lock = SynchronizedObject()
    private data class TargetRef(
        val stream: StreamItem,
        val itemKey: String,
        val fileKey: String,
        val sourceToken: Any,
    )
    private var targets = emptyList<TargetRef>()

    internal fun clearOwnedTargets() = synchronized(lock) {
        targets = emptyList()
        focusedContentId = null
    }

    private var focusedContentId: String? = null

    fun isCloudStream(stream: StreamItem): Boolean = stream.addonId == CLOUD_ADDON_ID

    fun focus(contentId: String) {
        focusedContentId = contentId
    }

    fun isFocused(videoId: String, parentMetaId: String?): Boolean {
        val focused = focusedContentId ?: return false
        if (focused.equals(contentIdOf(videoId, parentMetaId), ignoreCase = true)) return true
        focusedContentId = null
        return false
    }

    private fun contentIdOf(videoId: String, parentMetaId: String?): String {
        val raw = parentMetaId ?: videoId
        val head = raw.substringBefore(':')
        return if (head.equals("tmdb", ignoreCase = true)) "tmdb:" + raw.split(':').getOrNull(1).orEmpty() else head
    }

    fun group(
        type: String,
        videoId: String,
        parentMetaId: String?,
        season: Int?,
        episode: Int?,
        label: String,
    ): AddonStreamGroup? {
        CloudLibraryRepository.ensureLoaded()
        val state = CloudLibraryRepository.currentOwnedState()
        if (state == null || !state.isEnabled || state.items.isEmpty()) {
            clearOwnedTargets()
            return null
        }
        // This legacy source is currently not wired into the stream repository.
        // Match already known metadata only; do not activate detached lookups here.
        val contentId = contentIdOf(videoId, parentMetaId)
        val isSeries = !type.equals("movie", ignoreCase = true)
        val entries = state.items.asSequence()
            .flatMap { it.cloudTitleFiles().asSequence() }
            .filter { titleFile ->
                val parsed = titleFile.parsed ?: return@filter false
                val meta = CloudMetadataRepository.metaFor(parsed) ?: return@filter false
                val sameTitle = meta.imdbId.equals(contentId, ignoreCase = true) || meta.contentId.equals(contentId, ignoreCase = true) ||
                    "tmdb:${meta.tmdbId}".equals(contentId, ignoreCase = true)
                if (!sameTitle) return@filter false
                if (!isSeries) return@filter true
                parsed.episode == episode && (parsed.season ?: 1) == (season ?: 1)
            }
            .mapNotNull { titleFile -> titleFile.toTarget(label) }
            .toList()
        synchronized(lock) { targets = entries }
        if (entries.isEmpty()) return null
        return AddonStreamGroup(
            addonName = label,
            addonId = CLOUD_ADDON_ID,
            streams = entries.map { it.stream },
            isLoading = false,
        )
    }

    private fun CloudTitleFile.toTarget(label: String): TargetRef? {
        val token = item.sourceToken ?: return null
        val stream = StreamItem(
            name = "$label · ${item.providerName}",
            description = file.name,
            addonName = label,
            addonId = CLOUD_ADDON_ID,
            behaviorHints = StreamBehaviorHints(
                videoSize = file.sizeBytes,
                filename = file.name,
            ),
        )
        return TargetRef(stream, item.stableKey, file.stableKey, token)
    }

    suspend fun resolve(stream: StreamItem): StreamItem? {
        val target = synchronized(lock) { targets.singleOrNull { it.stream === stream } } ?: return null
        val state = CloudLibraryRepository.currentOwnedState() ?: return null
        val item = state.items.singleOrNull {
            it.stableKey == target.itemKey && it.sourceToken === target.sourceToken
        } ?: return null
        val file = item.files.singleOrNull { it.stableKey == target.fileKey } ?: return null
        val resolved = CloudLibraryRepository.resolvePlayback(item, file) as? CloudLibraryPlaybackResult.Success ?: return null
        return stream.copy(
            url = resolved.url,
            behaviorHints = stream.behaviorHints.copy(
                proxyHeaders = resolved.headers.takeIf { it.isNotEmpty() }?.let { StreamProxyHeaders(request = it) },
            ),
        )
    }

}
