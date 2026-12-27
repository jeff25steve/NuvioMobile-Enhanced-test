package com.nuvio.app.features.player

import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpGetTextWithHeaders

internal const val PlayerQualityAutoId = "auto"

data class PlayerQualityVariant(
    val id: String,
    val name: String,
    val width: Int?,
    val height: Int?,
    val bandwidth: Long?,
    val codecs: String,
    val audioGroupId: String?,
    val absoluteUri: String,
    val playbackUrl: String,
    val videoRange: String? = null,
    val frameRate: Double? = null,
) {
    val isAv1: Boolean
        get() = codecs.split(',').any { codec -> codec.trim().startsWith("av01", ignoreCase = true) }

    /** AV1 support depends on the device decoder and stream profile; playlist metadata cannot prove software-only decoding. */
    val isLikelyHardwareDecodable: Boolean?
        get() = if (isAv1) null else true

    val sortHeight: Int
        get() = height ?: name.filter { it.isDigit() }.toIntOrNull() ?: 0

    val displayLabel: String
        get() = buildString {
            append(qualityName)
            playerVideoRangeLabel(videoRange)?.let { append(" · ").append(it) }
            frameRate?.takeIf { it.isFinite() && it > 0.0 }?.let {
                append(" · ").append(formatFrameRate(it))
            }
            codecLabel.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            bandwidthLabel.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            if (isLikelyHardwareDecodable == false) append(" · Software decode")
        }

    val qualityName: String
        get() = when {
            name.isNotBlank() -> if (name.endsWith("p", ignoreCase = true)) name else "${name}p"
            height != null -> "${height}p"
            width != null -> "${width}w"
            else -> "Unknown"
        }

    val buttonQualityName: String
        get() = qualityName.toPlayerQualityButtonName()

    private val codecLabel: String
        get() = when {
            isAv1 -> "AV1"
            codecs.contains("hvc1", ignoreCase = true) || codecs.contains("hev1", ignoreCase = true) -> "HEVC"
            codecs.contains("avc1", ignoreCase = true) || codecs.contains("avc3", ignoreCase = true) -> "H.264"
            codecs.isNotBlank() -> codecs.split(',').lastOrNull()?.trim().orEmpty()
            else -> ""
        }

    private val bandwidthLabel: String
        get() {
            val value = bandwidth ?: return ""
            if (value <= 0L) return ""
            val mbps = value / 1_000_000.0
            return if (mbps >= 1.0) {
                "${formatOneDecimal(mbps)} Mbps"
            } else {
                "${formatOneDecimal(value / 1_000.0)} Kbps"
            }
        }
}

internal fun playerVideoRangeLabel(value: String?): String? = when (value?.trim()?.uppercase()) {
    "PQ" -> "HDR (PQ)"
    "HLG" -> "HDR (HLG)"
    "SDR" -> "SDR"
    else -> null
}

internal fun parsePlayerFrameRate(value: String?): Double? =
    value?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }

internal data class PlayerQualityVariantMetadata(
    val videoRange: String?,
    val frameRate: Double?,
)

internal fun parsePlayerQualityVariantMetadata(
    attributes: Map<String, String>,
): PlayerQualityVariantMetadata {
    val videoRange = when (attributes["VIDEO-RANGE"]?.trim()?.uppercase()) {
        "PQ" -> "PQ"
        "HLG" -> "HLG"
        "SDR" -> "SDR"
        else -> null
    }
    return PlayerQualityVariantMetadata(
        videoRange = videoRange,
        frameRate = parsePlayerFrameRate(attributes["FRAME-RATE"]),
    )
}

private fun formatFrameRate(value: Double): String {
    val rounded = kotlin.math.round(value * 100.0) / 100.0
    val text = rounded.toString()
    return "${if (text.endsWith(".0")) text.dropLast(2) else text} fps"
}

data class PlayerQualitySelectionState(
    val isLoading: Boolean = false,
    val sourceUrl: String = "",
    val variants: List<PlayerQualityVariant> = emptyList(),
    val recommendedVariantId: String? = null,
    val errorMessage: String? = null,
    val isResolved: Boolean = false,
    val adaptiveAutoSelection: Boolean = false,
) {
    val hasSelectableQualities: Boolean
        get() = variants.size > 1

    fun selectedVariantFor(selectedVariantId: String?): PlayerQualityVariant? =
        when {
            selectedVariantId.isNullOrBlank() || selectedVariantId == PlayerQualityAutoId -> {
                variants.firstOrNull { it.id == recommendedVariantId }
            }
            else -> variants.firstOrNull { it.id == selectedVariantId }
        }

    fun selectedVariantForDisplay(selectedVariantId: String?): PlayerQualityVariant? {
        val isAutoSelection = selectedVariantId.isNullOrBlank() || selectedVariantId == PlayerQualityAutoId
        return selectedVariantFor(selectedVariantId).takeUnless { adaptiveAutoSelection && isAutoSelection }
    }

    fun playbackUrlFor(selectedVariantId: String?): String? {
        val isAutoSelection = selectedVariantId.isNullOrBlank() || selectedVariantId == PlayerQualityAutoId
        if (adaptiveAutoSelection && isAutoSelection) {
            return sourceUrl.takeIf { it.isNotBlank() }
        }
        return selectedVariantFor(selectedVariantId)?.playbackUrl ?: sourceUrl.takeIf { it.isNotBlank() }
    }

    fun labelFor(selectedVariantId: String?, forButton: Boolean = false): String? {
        val selected = selectedVariantFor(selectedVariantId)
        return if (forButton) {
            selected?.buttonQualityName
        } else {
            selected?.qualityName
        }
    }
}

internal fun shouldResolveHlsQualityForPanel(
    nativeAdaptivePlayback: Boolean,
    qualityPanelVisible: Boolean,
    initialLoadCompleted: Boolean,
    qualityState: PlayerQualitySelectionState,
): Boolean =
    nativeAdaptivePlayback &&
        qualityPanelVisible &&
        initialLoadCompleted &&
        !qualityState.isResolved

internal object PlayerQualityResolver {
    private val log = Logger.withTag("PlayerQuality")

    suspend fun resolve(
        sourceUrl: String,
        requestHeaders: Map<String, String> = emptyMap(),
        loadPlaylist: suspend (String, Map<String, String>) -> String = { url, headers ->
            if (headers.isEmpty()) httpGetText(url) else httpGetTextWithHeaders(url, headers)
        },
    ): PlayerQualitySelectionState {
        val normalizedUrl = sourceUrl.trim()
        if (!looksLikeHlsPlaylist(normalizedUrl)) {
            InAppLogger.debug(
                "Player/Quality",
                "skip HLS quality inspection url=${InAppLogger.redactUrl(normalizedUrl)}",
            )
            return PlayerQualitySelectionState(sourceUrl = normalizedUrl)
        }

        InAppLogger.info(
            "Player/Quality",
            "inspect HLS master url=${InAppLogger.redactUrl(normalizedUrl)} " +
                "requestHeaders=${InAppLogger.headerKeys(requestHeaders)}",
        )

        val playlistText = runCatchingUnlessCancelled {
            loadPlaylist(normalizedUrl, requestHeaders)
        }.also {
            // A transport may return normally (or report an ordinary error) after its caller is cancelled.
            currentCoroutineContext().ensureActive()
        }.onFailure { error ->
            log.w(error) { "Failed to fetch HLS master playlist for quality detection" }
            InAppLogger.warn(
                "Player/Quality",
                "inspect HLS master failed url=${InAppLogger.redactUrl(normalizedUrl)} " +
                    "error=${InAppLogger.throwableSummary(error)}",
            )
        }.getOrNull() ?: return PlayerQualitySelectionState(
            sourceUrl = normalizedUrl,
            errorMessage = "Unable to inspect HLS quality variants.",
        )

        if (!playlistText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            InAppLogger.debug(
                "Player/Quality",
                "HLS playlist is not a master playlist url=${InAppLogger.redactUrl(normalizedUrl)} " +
                    "chars=${playlistText.length}",
            )
            return PlayerQualitySelectionState(sourceUrl = normalizedUrl)
        }

        val parsed = HlsMasterPlaylist.parse(normalizedUrl, playlistText)
        if (parsed.variants.isEmpty()) {
            InAppLogger.warn(
                "Player/Quality",
                "HLS master parsed with no variants url=${InAppLogger.redactUrl(normalizedUrl)} chars=${playlistText.length}",
            )
            return PlayerQualitySelectionState(sourceUrl = normalizedUrl)
        }

        val variants = parsed.variants.mapIndexedNotNull { index, variant ->
            currentCoroutineContext().ensureActive()
            val sanitized = parsed.buildSanitizedMasterPlaylist(variant)
            val playbackUrl = writeTemporaryHlsPlaylist(sanitized)
            if (playbackUrl == null) {
                log.w { "Failed to write sanitized HLS playlist for variant=${variant.name.ifBlank { variant.id }}" }
                InAppLogger.warn(
                    "Player/Quality",
                    "failed to write temporary playlist variant=${variant.name.ifBlank { variant.id }} " +
                        "declared=${variant.width ?: 0}x${variant.height ?: 0}",
                )
                null
            } else {
                variant.toUiVariant(index = index, playbackUrl = playbackUrl)
            }
        }

        currentCoroutineContext().ensureActive()
        if (variants.isEmpty()) {
            InAppLogger.warn(
                "Player/Quality",
                "HLS variants detected but none prepared url=${InAppLogger.redactUrl(normalizedUrl)} " +
                    "rawVariants=${parsed.variants.size}",
            )
            return PlayerQualitySelectionState(
                sourceUrl = normalizedUrl,
                errorMessage = "Unable to prepare HLS quality variants.",
            )
        }

        val recommended = chooseRecommendedVariant(variants)
        log.i {
            "Detected HLS qualities count=${variants.size} recommended=${recommended?.displayLabel.orEmpty()} url=${redactUrl(normalizedUrl)}"
        }
        InAppLogger.info(
            "Player/Quality",
            "detected HLS qualities count=${variants.size} recommended=${recommended?.qualityName.orEmpty()} " +
                "variants=${variants.joinToString(separator = ",") { it.qualityName }} " +
                "url=${InAppLogger.redactUrl(normalizedUrl)}",
        )
        return PlayerQualitySelectionState(
            sourceUrl = normalizedUrl,
            variants = variants,
            recommendedVariantId = recommended?.id,
        )
    }

    internal fun chooseRecommendedVariant(variants: List<PlayerQualityVariant>): PlayerQualityVariant? {
        // Unknown AV1 capability is not evidence of software-only decoding.
        val compatible = variants.filter { it.isLikelyHardwareDecodable != false }
        val pool = compatible.ifEmpty { variants }
        return pool.maxWithOrNull(compareBy<PlayerQualityVariant> { it.sortHeight }.thenBy { it.bandwidth ?: 0L })
    }
}

private data class HlsMasterPlaylist(
    val baseUrl: String,
    val headerLines: List<String>,
    val mediaLines: List<HlsMediaLine>,
    val variants: List<HlsVariant>,
) {
    fun buildSanitizedMasterPlaylist(selected: HlsVariant): String = buildString {
        val sanitizedHeaderLines = headerLines.ifEmpty { listOf("#EXTM3U") }
        sanitizedHeaderLines.forEach { line ->
            append(line).append('\n')
        }

        val selectedAudioGroup = selected.audioGroupId
        mediaLines
            .filter { media ->
                selectedAudioGroup == null || media.groupId == selectedAudioGroup || media.type != "AUDIO"
            }
            .forEach { media ->
                append(media.rewrittenLine).append('\n')
            }

        append(selected.streamInfoLine).append('\n')
        append(selected.absoluteUri).append('\n')
    }

    companion object {
        fun parse(baseUrl: String, playlistText: String): HlsMasterPlaylist {
            val headerLines = mutableListOf<String>()
            val mediaLines = mutableListOf<HlsMediaLine>()
            val variants = mutableListOf<HlsVariant>()
            val lines = playlistText
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            var index = 0
            while (index < lines.size) {
                val line = lines[index]
                when {
                    line.startsWith("#EXT-X-MEDIA", ignoreCase = true) -> {
                        val attributes = parseAttributes(line.substringAfter(':', ""))
                        val uri = attributes["URI"]
                        mediaLines += HlsMediaLine(
                            type = attributes["TYPE"].orEmpty(),
                            groupId = attributes["GROUP-ID"],
                            rewrittenLine = if (uri != null) {
                                rewriteHlsAttribute(line, "URI", absolutizeHlsUri(baseUrl, uri))
                            } else {
                                line
                            },
                        )
                    }
                    line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) -> {
                        val attributes = parseAttributes(line.substringAfter(':', ""))
                        val metadata = parsePlayerQualityVariantMetadata(attributes)
                        val uriIndex = (index + 1 until lines.size)
                            .firstOrNull { candidate -> !lines[candidate].startsWith("#") }
                        if (uriIndex != null) {
                            val variantUri = lines[uriIndex]
                            variants += HlsVariant(
                                id = "q${variants.size}",
                                streamInfoLine = line,
                                name = attributes["NAME"].orEmpty().trim('"'),
                                width = attributes["RESOLUTION"]?.substringBefore('x')?.toIntOrNull(),
                                height = attributes["RESOLUTION"]?.substringAfter('x', "")?.toIntOrNull(),
                                bandwidth = attributes["BANDWIDTH"]?.toLongOrNull(),
                                codecs = attributes["CODECS"].orEmpty(),
                                audioGroupId = attributes["AUDIO"],
                                absoluteUri = absolutizeHlsUri(baseUrl, variantUri),
                                videoRange = metadata.videoRange,
                                frameRate = metadata.frameRate,
                            )
                            index = uriIndex
                        }
                    }
                    line.startsWith("#EXTM3U", ignoreCase = true) ||
                        line.startsWith("#EXT-X-VERSION", ignoreCase = true) ||
                        line.startsWith("#EXT-X-INDEPENDENT-SEGMENTS", ignoreCase = true) ||
                        line.startsWith("#EXT-X-START", ignoreCase = true) -> {
                        headerLines += line
                    }
                }
                index++
            }

            return HlsMasterPlaylist(
                baseUrl = baseUrl,
                headerLines = headerLines.distinct(),
                mediaLines = mediaLines,
                variants = variants,
            )
        }
    }
}

private data class HlsMediaLine(
    val type: String,
    val groupId: String?,
    val rewrittenLine: String,
)

private data class HlsVariant(
    val id: String,
    val streamInfoLine: String,
    val name: String,
    val width: Int?,
    val height: Int?,
    val bandwidth: Long?,
    val codecs: String,
    val audioGroupId: String?,
    val absoluteUri: String,
    val videoRange: String?,
    val frameRate: Double?,
) {
    fun toUiVariant(index: Int, playbackUrl: String): PlayerQualityVariant = PlayerQualityVariant(
        id = id.ifBlank { "q$index" },
        name = name,
        width = width,
        height = height,
        bandwidth = bandwidth,
        codecs = codecs,
        audioGroupId = audioGroupId,
        absoluteUri = absoluteUri,
        playbackUrl = playbackUrl,
        videoRange = videoRange,
        frameRate = frameRate,
    )
}

internal expect fun writeTemporaryHlsPlaylist(playlistText: String): String?

private fun looksLikeHlsPlaylist(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return path.endsWith(".m3u8") || url.contains(".m3u8", ignoreCase = true)
}

internal fun playerQualityNameForResolution(
    width: Int?,
    height: Int?,
    forButton: Boolean = false,
): String? {
    val w = width?.takeIf { it > 0 } ?: 0
    val h = height?.takeIf { it > 0 } ?: 0
    if (w <= 0 && h <= 0) return null
    val label = when {
        w >= 3840 || h >= 2160 -> "2160p"
        w >= 2560 || h >= 1440 -> "1440p"
        w >= 1920 || h >= 1080 -> "1080p"
        w >= 1280 || h >= 720 -> "720p"
        w >= 854 || h >= 480 -> "480p"
        w >= 640 || h >= 360 -> "360p"
        h > 0 -> "${h}p"
        else -> "${w}w"
    }
    return if (forButton) label.toPlayerQualityButtonName() else label
}

internal fun playerQualityNameForHeight(height: Int?, forButton: Boolean = false): String? =
    playerQualityNameForResolution(width = null, height = height, forButton = forButton)

internal fun String.toPlayerQualityButtonName(): String =
    if (equals("2160p", ignoreCase = true)) "4K UHD" else this

private fun parseAttributes(attributeText: String): Map<String, String> {
    val attributes = linkedMapOf<String, String>()
    var index = 0
    while (index < attributeText.length) {
        while (index < attributeText.length && (attributeText[index] == ',' || attributeText[index].isWhitespace())) index++
        val keyStart = index
        while (index < attributeText.length && attributeText[index] != '=') index++
        if (index >= attributeText.length) break
        val key = attributeText.substring(keyStart, index).trim().uppercase()
        index++
        val value = if (index < attributeText.length && attributeText[index] == '"') {
            index++
            val valueStart = index
            while (index < attributeText.length && attributeText[index] != '"') index++
            val quoted = attributeText.substring(valueStart, index)
            if (index < attributeText.length && attributeText[index] == '"') index++
            quoted
        } else {
            val valueStart = index
            while (index < attributeText.length && attributeText[index] != ',') index++
            attributeText.substring(valueStart, index).trim()
        }
        if (key.isNotBlank()) attributes[key] = value
        while (index < attributeText.length && attributeText[index] != ',') index++
    }
    return attributes
}

internal fun rewriteHlsAttribute(line: String, attributeName: String, value: String): String {
    val pattern = Regex("$attributeName=\"[^\"]*\"", RegexOption.IGNORE_CASE)
    return if (pattern.containsMatchIn(line)) {
        pattern.replace(line) { "$attributeName=\"$value\"" }
    } else {
        "$line,$attributeName=\"$value\""
    }
}

internal fun absolutizeHlsUri(baseUrl: String, uri: String): String {
    val trimmed = uri.trim().trim('"')
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return trimmed
    }

    // RFC 3986 §5.2: resolve a relative path against the base path, never its
    // query or fragment (which can themselves contain slash characters).
    val basePathUrl = baseUrl.substringBefore('#').substringBefore('?')
    val schemeSeparator = basePathUrl.indexOf("://")
    if (schemeSeparator <= 0) return trimmed
    val scheme = basePathUrl.substring(0, schemeSeparator)
    val authorityEnd = basePathUrl.indexOf('/', startIndex = schemeSeparator + 3)
    val origin = if (authorityEnd < 0) basePathUrl else basePathUrl.substring(0, authorityEnd)

    if (trimmed.startsWith("//")) return "$scheme:$trimmed"
    if (trimmed.startsWith('/')) return origin + trimmed
    if (trimmed.startsWith('?')) return basePathUrl + trimmed

    val directory = if (authorityEnd < 0) origin else basePathUrl.substringBeforeLast('/')
    return "$directory/$trimmed"
}

private fun formatOneDecimal(value: Double): String {
    val rounded = kotlin.math.round(value * 10.0) / 10.0
    val asText = rounded.toString()
    return if (asText.endsWith(".0")) asText.dropLast(2) else asText
}

private fun redactUrl(url: String): String = url.substringBefore('?')
