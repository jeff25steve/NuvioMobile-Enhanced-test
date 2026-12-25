package com.nuvio.app.features.watchprogress

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** The actual launch identity, not only the provider's potentially shared playback ID. */
@Serializable
internal data class ResumePromptIdentity(
    val videoId: String,
    val parentMetaId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
) {
    fun resolve(
        lookup: (String, String?, Int?, Int?) -> WatchProgressEntry?,
    ): WatchProgressEntry? = lookup(videoId, parentMetaId, seasonNumber, episodeNumber)
}

internal fun ResumePromptIdentity.encode(): String = Json.encodeToString(this)

/** Keep older video-only markers readable; never select a different known alias. */
internal fun decodeResumePromptIdentity(videoId: String?, payload: String?): ResumePromptIdentity? {
    val legacyVideoId = videoId?.takeIf(String::isNotBlank) ?: return null
    if (payload.isNullOrBlank()) return ResumePromptIdentity(videoId = legacyVideoId)
    // An identity payload that cannot be read consistently must not pick a different title.
    return runCatching { Json.decodeFromString<ResumePromptIdentity>(payload) }
        .getOrNull()
        ?.takeIf { it.videoId == legacyVideoId }
}
