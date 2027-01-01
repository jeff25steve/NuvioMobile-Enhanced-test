package com.nuvio.app.features.streams

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlinx.coroutines.flow.Flow

internal data class StreamSearchPluginGroupIdentity(
    val grouped: Boolean,
    val scraperTokens: List<Any>,
    val presentationToken: Any? = null,
) {
    override fun toString(): String = "StreamSearchPluginGroupIdentity"
}

/** Opaque snapshots, never raw manifest URLs, plugin credentials or resolver key hashes. */
internal data class StreamSearchSourceConfiguration(
    val addonTokens: List<Any>,
    val serverIds: List<String>,
    val serverRevision: Int,
    val pluginGroups: List<StreamSearchPluginGroupIdentity>,
    val usenetToken: Any?,
    val pluginSettingsToken: Any? = null,
) {
    override fun toString(): String = "StreamSearchSourceConfiguration"
}

/** Preserve the actual provider request type and independently identify its typed parent. */
internal data class StreamSearchMediaKey(
    val requestType: String,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val parentId: String?,
    val parentType: String?,
) {
    override fun toString(): String = "StreamSearchMediaKey"
}

internal fun streamSearchMediaKey(
    type: String,
    videoId: String,
    season: Int?,
    episode: Int?,
    parentId: String?,
    parentType: String? = type,
): StreamSearchMediaKey {
    val canonicalParentType = when (val normalized = parentType?.trim()?.lowercase()) {
        "movie", "film" -> "movie"
        "series", "tv", "show", "tvshow" -> "series"
        else -> normalized?.takeIf { it.isNotEmpty() }
    }
    val canonicalParentId = parentId?.trim()?.takeIf { it.isNotEmpty() }
        ?: videoId.takeIf { canonicalParentType == "movie" && season == null && episode == null }
    return StreamSearchMediaKey(type, videoId, season, episode, canonicalParentId, canonicalParentType)
}

internal class StreamSearchAuthorityKey(
    val profileId: Int,
    private val metadataKey: Any,
    private val resolverToken: Any?,
) {
    override fun equals(other: Any?): Boolean = other is StreamSearchAuthorityKey &&
        profileId == other.profileId && metadataKey == other.metadataKey && resolverToken === other.resolverToken

    override fun hashCode(): Int = 31 * profileId + metadataKey.hashCode()
    override fun toString(): String = "StreamSearchAuthorityKey"
}

internal data class StreamSearchKey(
    val authority: StreamSearchAuthorityKey,
    val media: StreamSearchMediaKey,
    val configuration: StreamSearchSourceConfiguration,
) {
    override fun toString(): String = "StreamSearchKey"
}

internal class StreamSearchAuthority(
    val profileId: Int,
    private val metadataOwner: MetadataAccessOwner,
    resolverToken: Any?,
    val changes: Flow<Unit>,
    private val resolverFence: ((() -> Unit) -> Boolean),
) {
    val key = StreamSearchAuthorityKey(profileId, metadataOwner.key, resolverToken)

    /** Account/profile → resolver → bounded caller commit. Never call under a source lock. */
    fun <T> readIfCurrent(action: () -> T): T? {
        var result: T? = null
        val admitted = metadataOwner.readIfCurrent {
            resolverFence { result = action() }
        }
        return result.takeIf { admitted == true }
    }

    fun isCurrent(): Boolean = readIfCurrent { true } == true

    fun keyFor(media: StreamSearchMediaKey, configuration: StreamSearchSourceConfiguration): StreamSearchKey? =
        StreamSearchKey(key, media, configuration).takeIf { isCurrent() }
}

/** Local rendered results must not skip the newly admitted owner's shared search. */
internal data class LocalStreamRequestKey(
    val authority: StreamSearchAuthorityKey?,
    val media: StreamSearchMediaKey,
    val pluginGrouping: Boolean,
    val manualSelection: Boolean = false,
    val configuration: StreamSearchSourceConfiguration? = null,
) {
    override fun toString(): String = "LocalStreamRequestKey"
}

/** Deterministic UI request token includes the same typed media identity, without delimiter ambiguity. */
internal fun streamSearchRequestToken(key: StreamSearchMediaKey, manualSelection: Boolean): String {
    fun part(value: String?): String = value?.let { "${it.length}:$it" } ?: "-"
    return listOf(
        part(key.requestType), part(key.videoId), part(key.season?.toString()), part(key.episode?.toString()),
        part(key.parentId), part(key.parentType), manualSelection.toString(),
    ).joinToString("|")
}

/** A prepared automatic source belongs to one exact refresh attempt, not a title-level UI token. */
internal class StreamSearchAttempt(
    private val token: Any,
    val key: LocalStreamRequestKey,
    val authority: StreamSearchAuthority,
    val requestToken: String,
    val stream: StreamItem,
) {
    fun matches(
        currentToken: Any?,
        currentKey: LocalStreamRequestKey?,
        currentAuthority: StreamSearchAuthority?,
        currentState: StreamsUiState,
    ): Boolean = currentToken === token && currentKey === key && currentAuthority === authority &&
        currentState.requestToken == requestToken && currentState.autoPlayStream == stream
}
