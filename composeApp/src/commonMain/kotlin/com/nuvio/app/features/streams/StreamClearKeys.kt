package com.nuvio.app.features.streams

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Normalizes `behaviorHints.clearKeys` to `kid:key,kid:key` in lowercase hex. Accepts a `{kid: key}`
 * object, a `[{kid, k}]` array or a `kid:key,kid:key` string; each side is hex (UUID dashes allowed)
 * or base64/base64url and must be 16 bytes. Identical duplicate pairs collapse; conflicting keys
 * for one KID and inputs larger than the supported bounds are rejected. The keys are secret:
 * never log them.
 */
private const val MAX_STREAM_CLEAR_KEY_PAIRS = 64
private const val MAX_STREAM_CLEAR_KEY_INPUT_CHARS = 8_192
private const val MAX_STREAM_CLEAR_KEY_COMPONENT_CHARS = 64

fun JsonElement?.toStreamClearKeys(): String? {
    val pairs: List<Pair<String?, String?>> = when (this) {
        is JsonPrimitive -> {
            val raw = contentOrNull.orEmpty()
            if (raw.length > MAX_STREAM_CLEAR_KEY_INPUT_CHARS) return null
            val entries = raw.split(',', ';')
            if (entries.size > MAX_STREAM_CLEAR_KEY_PAIRS) return null
            entries.map {
                it.substringBefore(':', "") to it.substringAfter(':', "")
            }
        }
        is JsonObject -> {
            if (size > MAX_STREAM_CLEAR_KEY_PAIRS) return null
            entries.map { (kid, key) -> kid to (key as? JsonPrimitive)?.contentOrNull }
        }
        is JsonArray -> {
            if (size > MAX_STREAM_CLEAR_KEY_PAIRS) return null
            mapNotNull { entry ->
                (entry as? JsonObject)?.let {
                    (it["kid"] as? JsonPrimitive)?.contentOrNull to (it["k"] as? JsonPrimitive)?.contentOrNull
                }
            }
        }
        else -> return null
    }

    val normalizedByKid = linkedMapOf<String, String>()
    pairs.forEach { (rawKid, rawKey) ->
        val kid = clearKeyHex(rawKid) ?: return@forEach
        val key = clearKeyHex(rawKey) ?: return@forEach
        val existing = normalizedByKid[kid]
        if (existing != null && existing != key) return null
        normalizedByKid[kid] = key
    }
    return normalizedByKid.entries
        .joinToString(",") { (kid, key) -> "$kid:$key" }
        .ifEmpty { null }
}

private val clearKeyBase64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

private fun clearKeyHex(value: String?): String? {
    val text = value?.trim().orEmpty()
    if (text.isEmpty() || text.length > MAX_STREAM_CLEAR_KEY_COMPONENT_CHARS) return null
    val hex = text.replace("-", "")
    if (hex.length == 32 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return hex.lowercase()
    val bytes = runCatching { clearKeyBase64.decode(text.replace('+', '-').replace('/', '_')) }.getOrNull()
    return bytes?.takeIf { it.size == 16 }?.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

/**
 * ClearKey HLS is deliberately excluded until the pinned platform demuxers support the
 * encryption methods used by addon HLS streams. The current iOS FFmpeg build truncates
 * SAMPLE-AES-CTR to SAMPLE-AES; Android Media3 documents local ClearKey support for DASH/CENC.
 */
internal fun isClearKeyHlsPlayback(
    clearKeys: String?,
    streamType: String?,
    sourceUrl: String?,
    sourceAudioUrl: String?,
): Boolean {
    if (clearKeys.isNullOrBlank()) return false
    val isHlsType = streamType.equals("hls", ignoreCase = true) ||
        streamType.equals("m3u8", ignoreCase = true) ||
        streamType.equals("application/vnd.apple.mpegurl", ignoreCase = true) ||
        streamType.equals("application/x-mpegurl", ignoreCase = true)
    return isHlsType || sourceUrl.isHlsPlaylistUrl() || sourceAudioUrl.isHlsPlaylistUrl()
}

private fun String?.isHlsPlaylistUrl(): Boolean =
    this?.substringBefore('?')?.substringBefore('#')?.endsWith(".m3u8", ignoreCase = true) == true
