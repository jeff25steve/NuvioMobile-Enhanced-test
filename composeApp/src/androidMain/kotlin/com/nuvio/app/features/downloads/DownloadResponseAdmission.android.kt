package com.nuvio.app.features.downloads

import java.io.IOException
import java.util.Locale
import okhttp3.Response

/** A confirmed manifest or HTML response cannot be saved as a direct video. */
internal class UnsupportedDownloadResponseException : IOException("Unsupported stream format for downloads")

private val HLS_DOWNLOAD_MIME_TYPES = setOf(
    "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/mpegurl",
    "audio/mpegurl", "audio/x-mpegurl", "audio/vnd.apple.mpegurl",
)
private const val DOWNLOAD_RESPONSE_PREFIX_LIMIT = 16

/**
 * Metadata alone is not proof: servers can mislabel real video. Inspect only
 * a suspicious full response, and preserve the original source bytes. Stop
 * as soon as its prefix cannot be a known non-video format. Ordinary and
 * resumed mid-file responses do not incur any probe.
 */
internal fun requireDirectDownloadResponse(response: Response) {
    if (response.code == 206) return
    val mime = response.body.contentType()?.let { "${it.type}/${it.subtype}".lowercase(Locale.ROOT) }
    val path = response.request.url.pathSegments.lastOrNull()?.lowercase(Locale.ROOT).orEmpty()
    val hls = mime in HLS_DOWNLOAD_MIME_TYPES || path.endsWith(".m3u8")
    val dash = mime == "application/dash+xml" || path.endsWith(".mpd")
    val xhtml = mime == "application/xhtml+xml"
    val html = mime == "text/html" || xhtml || path.endsWith(".html") || path.endsWith(".htm")
    if (!hls && !dash && !html) return

    val signatures = buildList {
        if (hls) add("#extm3u")
        if (dash) add("<mpd")
        if (dash || xhtml) add("<?xml")
        if (html) {
            add("<html")
            add("<!doctype html")
        }
    }

    // peek() retains every byte for the actual transfer. Do not request all
    // 16 bytes at once: a mislabeled binary prefix often rules out every
    // signature immediately, including when a server sends one byte at a time.
    response.body.source().peek().use { source ->
        val prefix = StringBuilder(DOWNLOAD_RESPONSE_PREFIX_LIMIT)
        var bomState = 0
        repeat(DOWNLOAD_RESPONSE_PREFIX_LIMIT) { index ->
            if (!source.request(1L)) return
            val byte = source.readByte().toInt() and 0xff
            if (index == 0 && byte == 0xef) {
                bomState = 1
                return@repeat
            }
            if (bomState == 1) {
                if (byte != 0xbb) return
                bomState = 2
                return@repeat
            }
            if (bomState == 2) {
                if (byte != 0xbf) return
                bomState = 0
                return@repeat
            }
            if (prefix.isEmpty() && (byte == 0x20 || byte == 0x09 || byte == 0x0a || byte == 0x0d)) return@repeat
            if (byte !in 0x20..0x7e) return
            prefix.append(byte.toChar().lowercaseChar())
            val seen = prefix.toString()
            if (signatures.any { it == seen }) throw UnsupportedDownloadResponseException()
            if (signatures.none { it.startsWith(seen) }) return
        }
    }
}
