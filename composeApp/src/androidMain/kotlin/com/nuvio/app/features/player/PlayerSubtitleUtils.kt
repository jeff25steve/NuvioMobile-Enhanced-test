package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes

internal object PlayerSubtitleUtils {
    fun normalizeLanguageCode(lang: String): String =
        SubtitleLanguageMatching.normalizeLanguageCode(lang)

    fun matchesLanguageCode(language: String?, target: String): Boolean =
        SubtitleLanguageMatching.matchesLanguageCode(language, target)

    fun detectTrackLanguageVariant(language: String?, name: String?, trackId: String?): String =
        SubtitleLanguageMatching.detectTrackLanguageVariant(language, name, trackId)

    internal val BRAZILIAN_TAGS = SubtitleLanguageMatching.BRAZILIAN_TAGS
    internal val EUROPEAN_PT_TAGS = SubtitleLanguageMatching.EUROPEAN_PT_TAGS
    internal val LATINO_TAGS = SubtitleLanguageMatching.LATINO_TAGS
    internal val CASTILIAN_TAGS = SubtitleLanguageMatching.CASTILIAN_TAGS

    fun mimeTypeFromUrl(url: String): String {
        val normalizedPath = url
            .substringBefore('#')
            .substringBefore('?')
            .trimEnd('/')
            .lowercase()

        return when {
            normalizedPath.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
            normalizedPath.endsWith(".vtt") || normalizedPath.endsWith(".webvtt") -> MimeTypes.TEXT_VTT
            normalizedPath.endsWith(".ass") || normalizedPath.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            normalizedPath.endsWith(".ttml") || normalizedPath.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    // Loaded only when a sidecar is parsed, not when matching track languages.
    private object Signatures {
        val dialogue = Regex("""(?im)^\s*Dialogue:""")
        private const val TIMING = """\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}\s*-->\s*\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}"""
        val numbered = Regex("""(?m)^\d+\s*\r?\n$TIMING""")
        val unnumbered = Regex("""(?m)^$TIMING""")
    }

    private fun sniffSubtitleMimeType(cleaned: String, fallback: String): String {
        val start = cleaned.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return fallback
        val head = cleaned.substring(start, start + minOf(4_000, cleaned.length - start))
        if (head.startsWith("WEBVTT", ignoreCase = true)) return MimeTypes.TEXT_VTT

        if (
            head.startsWith("[Script Info]", ignoreCase = true) ||
            head.contains("[V4+ Styles]", ignoreCase = true) ||
            head.contains("[V4 Styles]", ignoreCase = true) ||
            Signatures.dialogue.containsMatchIn(head)
        ) {
            return MimeTypes.TEXT_SSA
        }

        val lowerHead = head.lowercase()
        if (
            (lowerHead.startsWith("<?xml") || lowerHead.contains("<tt ")) &&
            (lowerHead.contains("ttml") || lowerHead.contains(":tt") || lowerHead.contains("<tt "))
        ) {
            return MimeTypes.APPLICATION_TTML
        }

        if (
            Signatures.numbered.containsMatchIn(head.take(800)) ||
            Signatures.unnumbered.containsMatchIn(head.take(400))
        ) {
            return MimeTypes.APPLICATION_SUBRIP
        }

        return fallback
    }

    /** Input has already had BOMs removed. The sniffed type is always the first candidate. */
    fun sidecarMimeCandidates(cleaned: String, sourceUrl: String): List<String> {
        val fromUrl = mimeTypeFromUrl(sourceUrl)
        val sniffed = sniffSubtitleMimeType(cleaned, fromUrl)
        return linkedSetOf(
            sniffed,
            fromUrl,
            MimeTypes.APPLICATION_SUBRIP,
            MimeTypes.TEXT_VTT,
            MimeTypes.TEXT_SSA,
            MimeTypes.APPLICATION_TTML
        ).toList()
    }
}
