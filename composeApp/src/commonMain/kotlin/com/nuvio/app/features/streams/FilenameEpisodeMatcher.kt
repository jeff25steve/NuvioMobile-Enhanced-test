package com.nuvio.app.features.streams

/**
 * Builds a target filename only from an unambiguous single episode token.
 * This is a preference hint, never a proof of the actual media content.
 */
object FilenameEpisodeMatcher {
    private const val MAX_FILENAME_LENGTH = 4096

    private enum class Syntax { SEASON_EPISODE, SEASON_X_EPISODE, EPISODE_ONLY }

    private data class EpisodeToken(val syntax: Syntax, val match: MatchResult) {
        val seasonDigits: String? = when (syntax) {
            Syntax.SEASON_EPISODE -> match.groupValues[2]
            Syntax.SEASON_X_EPISODE -> match.groupValues[1]
            Syntax.EPISODE_ONLY -> null
        }
        val episodeDigits: String = when (syntax) {
            Syntax.SEASON_EPISODE -> match.groupValues[4]
            Syntax.SEASON_X_EPISODE -> match.groupValues[3]
            Syntax.EPISODE_ONLY -> match.groupValues[2]
        }
        val season: Int? = seasonDigits?.toIntOrNull()
        val episode: Int? = episodeDigits.toIntOrNull()

        fun replace(filename: String, nextSeason: Int?, nextEpisode: Int): String? {
            if (nextEpisode !in 0..9999 || (nextSeason != null && nextSeason !in 0..999)) return null
            val episodeText = nextEpisode.toString().padStart(episodeDigits.length, '0')
            val seasonText = seasonDigits?.let {
                (nextSeason ?: season ?: return null).toString().padStart(it.length, '0')
            }
            val replacement = when (syntax) {
                Syntax.SEASON_EPISODE -> "${match.groupValues[1]}$seasonText${match.groupValues[3]}$episodeText"
                Syntax.SEASON_X_EPISODE -> "$seasonText${match.groupValues[2]}$episodeText"
                Syntax.EPISODE_ONLY -> "${match.groupValues[1]}$episodeText"
            }
            return filename.replaceRange(match.range, replacement)
        }
    }

    // First recognise coordinate-shaped text including malformed digit lengths;
    // then validate complete token boundaries rather than replacing a numeric prefix.
    private val seasonEpisode = Regex("""(?i)(S\s*)(\d+)(\s*E\s*)(\d+)""")
    private val seasonXEpisode = Regex("""(?<!\d)(\d{1,2})([xX])(\d+)""")
    private val episodeOnly = Regex("""(?i)\b(E[Pp]?[.\s]?)(\d+)""")
    private val followingRange = Regex("""(?i)^(?:\s*(?:[-–—~+&/,]|to\b)\s*(?:EP?[.\s]?)?|[\s._]+EP?[.\s]?)\d+(?![a-z0-9])""")

    private fun Char.isAsciiCoordinatePart(): Boolean = this in '0'..'9' || this in 'a'..'z' || this in 'A'..'Z'

    private fun singleEpisodeToken(filename: String): EpisodeToken? {
        if (filename.length > MAX_FILENAME_LENGTH || filename.isBlank()) return null
        val seasonTokens = seasonEpisode.findAll(filename).take(2).toList()
        if (seasonTokens.size > 1) return null
        val seasonMatch = seasonTokens.singleOrNull()
        val xTokens = seasonXEpisode.findAll(filename).take(2).toList()
        if (xTokens.size > 1 || (seasonMatch != null && xTokens.isNotEmpty())) return null
        val episodeTokens = episodeOnly.findAll(filename)
            // E 09 in "S 01 E 09" is part of the full token, not another episode.
            .filter { candidate -> seasonMatch == null || candidate.range.first !in seasonMatch.range }
            .take(2)
            .toList()
        val token = (listOfNotNull(seasonMatch?.let { EpisodeToken(Syntax.SEASON_EPISODE, it) }) +
            xTokens.map { EpisodeToken(Syntax.SEASON_X_EPISODE, it) } +
            episodeTokens.map { EpisodeToken(Syntax.EPISODE_ONLY, it) }).singleOrNull() ?: return null
        if (token.episodeDigits.length !in 1..4 || token.episode == null ||
            (token.seasonDigits != null && (token.seasonDigits.length !in 1..3 || token.season == null))
        ) return null
        val range = token.match.range
        if (filename.getOrNull(range.first - 1)?.isAsciiCoordinatePart() == true ||
            filename.getOrNull(range.last + 1)?.isAsciiCoordinatePart() == true ||
            followingRange.containsMatchIn(filename.substring(range.last + 1))
        ) return null
        return token
    }

    internal fun target(filename: String, season: Int?, episode: Int?): String? {
        // An unknown target episode is not episode zero (which can be a real special).
        if (episode == null) return filename
        return singleEpisodeToken(filename)?.replace(filename, season, episode)
    }

    fun buildNextFilename(
        filename: String,
        currentSeason: Int?,
        currentEpisode: Int,
        nextSeason: Int?,
        nextEpisode: Int
    ): String? {
        val token = singleEpisodeToken(filename) ?: return null
        if (token.episode != currentEpisode || (token.season != null && token.season != currentSeason)) return null
        return token.replace(filename, nextSeason, nextEpisode)
    }

    fun matches(candidateFilename: String?, expectedFilename: String?): Boolean {
        if (candidateFilename.isNullOrBlank() || expectedFilename.isNullOrBlank()) return false
        return candidateFilename.equals(expectedFilename, ignoreCase = true)
    }

    fun extractSeasonEpisode(filename: String): Pair<Int?, Int>? {
        val token = singleEpisodeToken(filename) ?: return null
        return token.season to (token.episode ?: return null)
    }

    /**
     * Only the explicit, complete SxxExx form is narrow enough for a negative
     * fast-path signal. Absolute numbers, x-style coordinates, ranges and absent
     * labels remain unknown; ordinary provider selection is not restricted.
     */
    internal fun allowsEarlyPreference(filename: String?, season: Int?, episode: Int?): Boolean {
        if (filename == null || season == null || episode == null ||
            season !in 0..999 || episode !in 0..9999
        ) return true
        val token = singleEpisodeToken(filename) ?: return true
        if (token.syntax != Syntax.SEASON_EPISODE) return true
        // Unicode title text glued to a coordinate may be a word/identifier.
        // Leave that evidence unknown rather than excluding a usable source.
        if (filename.getOrNull(token.match.range.first - 1)?.isLetterOrDigit() == true ||
            filename.getOrNull(token.match.range.last + 1)?.isLetterOrDigit() == true
        ) return true
        return token.season == season && token.episode == episode
    }
}

internal fun StreamItem.allowsEarlyEpisodePreference(season: Int?, episode: Int?): Boolean =
    FilenameEpisodeMatcher.allowsEarlyPreference(behaviorHints.filename, season, episode)

internal fun Sequence<StreamItem>.forEarlyBingeGroupEpisodePreference(
    bingeGroup: String?,
    season: Int?,
    episode: Int?,
): Sequence<StreamItem> {
    val group = bingeGroup?.trim().orEmpty()
    if (group.isEmpty()) return emptySequence()
    // The existing binge-only selector would reject other groups anyway.
    return filter { it.behaviorHints.bingeGroup == group && it.allowsEarlyEpisodePreference(season, episode) }
}

internal fun List<AddonStreamGroup>.preferredEpisodeStream(
    bingeGroup: String,
    expectedFilename: String?,
    infoHash: String?,
    canSelect: (StreamItem) -> Boolean = { true },
): StreamItem? {
    if (expectedFilename == null && infoHash == null) return null
    var firstHashMatch: StreamItem? = null
    for (group in this) {
        for (stream in group.streams) {
            if (stream.behaviorHints.bingeGroup != bingeGroup || !canSelect(stream)) continue
            if (expectedFilename != null &&
                FilenameEpisodeMatcher.matches(stream.behaviorHints.filename, expectedFilename)
            ) return stream
            // A later filename match outranks even the first matching torrent.
            if (firstHashMatch == null && infoHash != null &&
                stream.infoHash?.equals(infoHash, ignoreCase = true) == true
            ) {
                if (expectedFilename == null) return stream
                firstHashMatch = stream
            }
        }
    }
    return firstHashMatch
}
