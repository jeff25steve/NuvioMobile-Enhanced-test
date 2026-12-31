package com.nuvio.app.core.logging

private const val MAX_SOURCE_INSPECTION = 4_096
private const val MAX_LEADING_SPACE = 64

private enum class LogSourceKind(
    val prefix: String,
    val label: String,
    val hasAuthority: Boolean,
    val inspectPath: Boolean = true,
) {
    Https("https://", "https remote", true),
    Http("http://", "http remote", true),
    Rtsp("rtsp://", "rtsp remote", true),
    Rtmp("rtmp://", "rtmp remote", true),
    Rtmps("rtmps://", "rtmps remote", true),
    Smb("smb://", "smb remote", true),
    Ftp("ftp://", "ftp remote", true),
    Sftp("sftp://", "sftp remote", true),
    Udp("udp://", "udp remote", true),
    Tcp("tcp://", "tcp remote", true),
    Srt("srt://", "srt remote", true),
    Content("content://", "content URI", true),
    Resource("android.resource://", "resource URI", true),
    File("file:", "file local", false),
    Absolute("/", "local file", false),
    Inline("data:", "inline data", false, false),
    Magnet("magnet:", "magnet source", false, false),
}

/**
 * Diagnostics need source class and a known media format, not a stream URL.
 * Never emit an arbitrary scheme, authority, userinfo, path, query or fragment.
 * A short bounded scan is used only to recognize a fixed extension, not to
 * normalize or validate the original network request.
 */
internal fun safeLogSource(url: String?, maxLength: Int): String {
    val raw = url.orEmpty()
    val result = projectLogSource(raw)
    val limit = maxLength.coerceAtLeast(0)
    return if (result.length <= limit) result else result.take(limit) + "…"
}

private fun projectLogSource(raw: String): String {
    var start = 0
    while (start < raw.length && start < MAX_LEADING_SPACE && raw[start].isWhitespace()) start++
    if (start == raw.length) return "<empty>"
    if (start == MAX_LEADING_SPACE && raw[start].isWhitespace()) return "<unrecognized source>"
    val kind = LogSourceKind.entries.firstOrNull {
        raw.regionMatches(start, it.prefix, 0, it.prefix.length, ignoreCase = true)
    } ?: return "<unrecognized source>"
    if (!kind.inspectPath) return "<${kind.label}>"
    val scanEnd = minOf(raw.length, start + MAX_SOURCE_INSPECTION)
    var pathStart = start + kind.prefix.length
    if (kind.hasAuthority) {
        val authorityStart = pathStart
        while (pathStart < scanEnd && raw[pathStart] != '/' && raw[pathStart] != '?' && raw[pathStart] != '#') {
            if (raw[pathStart].isWhitespace() || raw[pathStart].isISOControl()) return "<unrecognized source>"
            pathStart++
        }
        if (pathStart == authorityStart || raw[pathStart - 1] == '@') return "<unrecognized source>"
        if (pathStart == scanEnd || raw[pathStart] != '/') return "<${kind.label}>"
    }
    var end = pathStart
    while (end < scanEnd && raw[end] != '?' && raw[end] != '#') {
        if (raw[end].isISOControl()) return "<${kind.label}>"
        end++
    }
    // A long uninspected path cannot certify its final extension.
    if (end == scanEnd && scanEnd < raw.length) return "<${kind.label}>"
    while (end > pathStart && raw[end - 1].isWhitespace()) end--
    val format = knownLogFormat(raw, pathStart, end)
    return if (format == null) "<${kind.label}>" else "<${kind.label}; $format>"
}

private fun knownLogFormat(raw: String, start: Int, end: Int): String? {
    // All supported extensions fit at most four ASCII characters. Do not copy
    // or expose an arbitrary filename or unknown extension.
    var dot = end - 1
    while (dot >= start && end - dot <= 5 && raw[dot] != '.' && raw[dot] != '/') dot--
    if (dot < start || end - dot > 5 || raw[dot] != '.' || dot + 1 == end) return null
    return when (raw.substring(dot + 1, end).lowercase()) {
        "m3u8" -> "HLS"
        "mpd" -> "DASH"
        "mp4" -> "MP4"
        "m4v" -> "M4V"
        "mkv" -> "Matroska"
        "webm" -> "WebM"
        "avi" -> "AVI"
        "mov" -> "QuickTime"
        "ts", "m2ts" -> "MPEG-TS"
        "iso" -> "ISO"
        "mp3" -> "MP3"
        "aac" -> "AAC"
        "m4a" -> "M4A"
        "flac" -> "FLAC"
        "opus" -> "Opus"
        "wav" -> "WAV"
        "srt" -> "SubRip"
        "vtt" -> "WebVTT"
        "ass", "ssa" -> "ASS/SSA"
        "sub" -> "Subtitle"
        else -> null
    }
}

// Sorted, known names only. Extension/malformed names and every value are
// intentionally absent from debug output; only the unknown count is useful.
private val knownLogHeaders = listOf(
    "accept", "accept-encoding", "accept-language", "authorization", "cache-control",
    "connection", "content-encoding", "content-length", "content-range", "content-type",
    "cookie", "etag", "host", "if-modified-since", "if-none-match", "if-range",
    "origin", "range", "referer", "transfer-encoding", "user-agent",
)

internal fun safeLogHeaderKeys(headers: Map<String, String>?): String {
    if (headers.isNullOrEmpty()) return "none"
    val seen = BooleanArray(knownLogHeaders.size)
    var other = 0
    for (key in headers.keys) {
        // No arbitrary header name allocation or control characters in output.
        if (key.length > 128) {
            other++
            continue
        }
        val trimmed = key.trim()
        if (trimmed.isEmpty()) continue
        val index = knownLogHeaders.indexOfFirst { it.equals(trimmed, ignoreCase = true) }
        if (index >= 0) seen[index] = true else other++
    }
    return buildString {
        for (index in knownLogHeaders.indices) {
            if (!seen[index]) continue
            if (isNotEmpty()) append(',')
            append(knownLogHeaders[index])
        }
        if (other > 0) {
            if (isNotEmpty()) append(',')
            append("other(")
            append(other)
            append(')')
        }
        if (isEmpty()) append("none")
    }
}

/** Throwable messages and nested causes can contain request/provider data. */
internal fun safeLogThrowableType(error: Throwable): String {
    val type = error::class.simpleName ?: return "Throwable"
    return type.takeIf { name ->
        name.length in 1..80 && name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }
    } ?: "Throwable"
}
