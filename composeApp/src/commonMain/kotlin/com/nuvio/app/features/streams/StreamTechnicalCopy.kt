package com.nuvio.app.features.streams

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlinx.atomicfu.atomic

/**
 * Clipboard-safe source hints. Values originate only from fixed enums, the
 * existing canonical language vocabulary, or an explicit declared byte count.
 * They are not verified decoded tracks and never include raw provider text.
 */
internal data class StreamTechnicalCopyInfo(
    val labels: List<String>,
    val declaredBytes: Long?,
) {
    fun clipboardText(heading: String, declaredSize: String?): String =
        listOfNotNull(heading, labels.takeIf { it.isNotEmpty() }?.joinToString(" · "), declaredSize)
            .joinToString("\n")
}

internal fun buildStreamTechnicalCopyInfo(info: SmartStreamInfo, declaredBytes: Long?): StreamTechnicalCopyInfo? {
    val labels = buildList {
        info.resolution?.let { add(it.label) }
        info.codec?.takeUnless { it == SmartCodec.OTHER }?.let { add(it.label) }
        info.hdr?.let { add(it.label) }
        // Stereo can be inferred from AAC without a channel count; never copy
        // that inference as a source declaration. Others are recognized hints.
        SmartAudio.entries.filter { it != SmartAudio.STEREO && it in info.audio }.forEach { add(it.label) }
        info.source?.let { add(it.label) }
        val languages = SmartLanguageReader.recognizedCopyCodes(info.languages.codes)
        if (languages.isNotEmpty()) add(languages.joinToString("/") { it.uppercase() })
    }
    val bytes = declaredBytes?.takeIf { it > 0L }
    return if (labels.isEmpty() && bytes == null) null else StreamTechnicalCopyInfo(labels, bytes)
}

internal fun StreamItem.technicalCopyInfo(): StreamTechnicalCopyInfo? =
    buildStreamTechnicalCopyInfo(SmartStreamQuality.read(this), behaviorHints.videoSize)

/** Queued callbacks must not survive disposal even if the last screen-active value was true. */
internal class StreamTechnicalCopyLifetime {
    private val active = atomic(true)
    fun isCurrent(): Boolean = active.value
    fun revoke() { active.value = false }
}

/** The exact visible row and admitted route owner, not a reconstructed link or media identity. */
internal class StreamTechnicalCopySelection(
    private val stream: StreamItem,
    private val owner: MetadataAccessOwner,
    private val lifetime: StreamTechnicalCopyLifetime,
    private val requestToken: String,
    private val selectedFilter: String?,
    val info: StreamTechnicalCopyInfo,
) {
    fun isCurrent(current: StreamsUiState, target: StreamItem?, screenActive: Boolean): Boolean =
        lifetime.isCurrent() && screenActive && target === stream && current.requestToken == requestToken &&
            current.selectedFilter == selectedFilter && current.containsExactRow(stream) && owner.isCurrent()

    override fun toString(): String = "StreamTechnicalCopySelection"
}

internal fun captureStreamTechnicalCopySelection(
    stream: StreamItem,
    owner: MetadataAccessOwner?,
    lifetime: StreamTechnicalCopyLifetime,
    expectedRequestToken: String,
    current: StreamsUiState,
    screenActive: Boolean,
): StreamTechnicalCopySelection? {
    if (!lifetime.isCurrent() || !screenActive || owner == null || !owner.isCurrent() ||
        current.requestToken != expectedRequestToken || !current.containsExactRow(stream)
    ) return null
    val info = stream.technicalCopyInfo() ?: return null
    if (!lifetime.isCurrent() || !owner.isCurrent()) return null
    return StreamTechnicalCopySelection(stream, owner, lifetime, expectedRequestToken, current.selectedFilter, info)
}

private fun StreamsUiState.containsExactRow(stream: StreamItem): Boolean =
    filteredGroups.any { group -> group.streams.any { it === stream } }
