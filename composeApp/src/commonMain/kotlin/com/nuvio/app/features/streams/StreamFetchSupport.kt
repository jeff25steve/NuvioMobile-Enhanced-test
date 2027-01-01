package com.nuvio.app.features.streams

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.plugins.PluginRepositoryItem
import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.PluginScraper
import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled as runCatchingUnlessCancelledCore
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.streams_plugin_repository_fallback
import org.jetbrains.compose.resources.getString

internal data class InstalledStreamAddonTarget(
    val addonName: String,
    val addonId: String,
    val manifest: AddonManifest,
    /** Installed addon's URL, used to place the built-in Usenet source among add-ons. */
    val manifestUrl: String = "",
    val presentationToken: Any? = null,
)

internal fun ManagedAddon.streamAddonInstanceId(manifestId: String): String =
    "addon:$manifestId:$manifestUrl"

internal data class PluginProviderGroup(
    val addonId: String,
    val addonName: String,
    val scrapers: List<PluginScraper>,
    val presentationToken: Any? = null,
)

internal sealed interface StreamLoadCompletion {
    data class Addon(val group: AddonStreamGroup) : StreamLoadCompletion {
        val availabilityPreview: Boolean get() = group.availabilityPreview
    }
    data class PluginScraper(
        val addonId: String,
        val streams: List<StreamItem>,
        val error: String?,
    ) : StreamLoadCompletion
}

internal fun List<PluginScraper>.toPluginProviderGroups(
    repositories: List<PluginRepositoryItem>,
    groupByRepository: Boolean,
): List<PluginProviderGroup> {
    if (!groupByRepository) {
        return map { scraper ->
            PluginProviderGroup(
                addonId = "plugin:${scraper.id}",
                addonName = scraper.name,
                scrapers = listOf(scraper),
            )
        }
    }

    val repoByUrl = repositories.associateBy { it.manifestUrl }
    return groupBy { it.repositoryUrl }
        .map { (repositoryUrl, scrapers) ->
            PluginProviderGroup(
                addonId = "plugin-repo:${repositoryUrl.lowercase()}",
                addonName = repoByUrl[repositoryUrl]?.name.orEmpty().ifBlank { repositoryUrl.fallbackRepositoryLabel() },
                scrapers = scrapers.sortedBy { it.name.lowercase() },
                presentationToken = repoByUrl[repositoryUrl]?.streamSearchPresentationToken,
            )
        }
        .sortedBy { it.addonName.lowercase() }
}

internal fun List<AddonStreamGroup>.toEmptyStateReason(anyLoading: Boolean): StreamsEmptyStateReason? {
    if (anyLoading || any { it.streams.isNotEmpty() }) {
        return null
    }

    return if (isNotEmpty() && all { !it.error.isNullOrBlank() }) {
        StreamsEmptyStateReason.StreamFetchFailed
    } else {
        StreamsEmptyStateReason.NoStreamsFound
    }
}

internal suspend fun <T> runCatchingUnlessCancelled(block: suspend () -> T): Result<T> =
    runCatchingUnlessCancelledCore(block)

internal fun PluginRuntimeResult.toStreamItem(
    scraper: PluginScraper,
    addonName: String = scraper.name,
    addonId: String = "plugin:${scraper.id}",
    includeScraperNameInSubtitle: Boolean = false,
): StreamItem {
    val subtitleParts = listOfNotNull(
        scraper.name.takeIf { includeScraperNameInSubtitle && it.isNotBlank() },
        quality?.takeIf { it.isNotBlank() },
        size?.takeIf { it.isNotBlank() },
        language?.takeIf { it.isNotBlank() },
    )
    val requestHeaders = headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val headerName = key.trim()
            val headerValue = value.trim()
            if (headerName.isBlank() || headerValue.isBlank() || headerName.equals("Range", ignoreCase = true)) {
                null
            } else {
                headerName to headerValue
            }
        }
        .toMap()

    return StreamItem(
        name = name ?: title,
        description = subtitleParts.joinToString(" • ").ifBlank { null },
        url = url,
        infoHash = infoHash,
        sourceName = scraper.name,
        addonName = addonName,
        addonId = addonId,
        streamType = normalizeStreamType(type),
        behaviorHints = if (requestHeaders.isEmpty()) {
            StreamBehaviorHints(clearKeys = clearKeys)
        } else {
            StreamBehaviorHints(
                notWebReady = true,
                proxyHeaders = StreamProxyHeaders(request = requestHeaders),
                clearKeys = clearKeys,
            )
        },
        externalSubtitles = subtitles?.mapNotNull {
            val subtitleUrl = remoteSubtitleUrl(it.url) ?: return@mapNotNull null
            StreamSubtitle(
                url = subtitleUrl,
                language = it.language,
                name = it.name,
                headers = it.headers
            )
        } ?: emptyList()
    )
}

internal fun List<StreamItem>.sortedForGroupedDisplay(): List<StreamItem> =
    sortedWith(
        compareBy<StreamItem>(
            { it.sourceName.orEmpty().lowercase() },
            { it.streamLabel.lowercase() },
            { it.streamSubtitle.orEmpty().lowercase() },
        ),
    )

/** Valid only for this exact transition. No earlier snapshots are retained in the merged list. */
internal class ScraperInsertion(
    val before: List<StreamItem>,
    val after: List<StreamItem>,
    val start: Int,
)

/** Each scraper publishes one source at a time into an already sorted plugin group. */
internal fun List<StreamItem>.mergeScraperStreams(
    incoming: List<StreamItem>,
    onInsertion: ((ScraperInsertion) -> Unit)? = null,
): List<StreamItem> {
    if (incoming.isEmpty()) return this
    if (isEmpty()) return incoming.sortedForGroupedDisplay()
    val name = incoming.first().sourceName
    val source = name.orEmpty().lowercase()
    // Mixed batches and colliding source names need the full stable tie-break order.
    if (incoming.any { it.sourceName != name }) return (this + incoming).sortedForGroupedDisplay()
    val match = binarySearch { it.sourceName.orEmpty().lowercase().compareTo(source) }
    if (match >= 0) return (this + incoming).sortedForGroupedDisplay()

    val insertion = -match - 1
    val merged = buildList<StreamItem>(size + incoming.size) {
        addAll(this@mergeScraperStreams.subList(0, insertion))
        addAll(incoming.sortedForGroupedDisplay())
        addAll(this@mergeScraperStreams.subList(insertion, this@mergeScraperStreams.size))
    }
    onInsertion?.invoke(ScraperInsertion(this, merged, insertion))
    return merged
}

private fun String.fallbackRepositoryLabel(): String {
    val withoutQuery = substringBefore("?")
    val withoutManifest = withoutQuery.removeSuffix("/manifest.json")
    val host = withoutManifest.substringAfter("://", withoutManifest).substringBefore('/')
    return host.ifBlank {
        withoutManifest.substringAfterLast('/').ifBlank {
            runBlocking { getString(Res.string.streams_plugin_repository_fallback) }
        }
    }
}
