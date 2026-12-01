package com.nuvio.app.features.voice

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.details.MetaDetails
import kotlin.math.roundToInt

private val VOICE_SEARCH_RELEASE_YEAR = Regex("(?:18|19|20|21)\\d{2}")

/** Prefer a complete ISO release date; otherwise use the first explicit four-digit year. */
internal fun voiceSearchReleaseYear(
    rawReleaseDate: String?,
    releaseInfo: String?,
): Int? {
    val rawYear = rawReleaseDate
        ?.trim()
        ?.take(4)
        ?.toIntOrNull()
        ?.takeIf { it in 1888..2199 }
    if (rawYear != null) return rawYear

    return VOICE_SEARCH_RELEASE_YEAR.find(releaseInfo.orEmpty())
        ?.value
        ?.toIntOrNull()
}

/** Best artwork first; retain the alternates so a broken landscape URL doesn't hide a poster. */
internal fun voiceSearchArtworkUrls(
    poster: String?,
    rawPosterUrl: String?,
    landscapePoster: String?,
    rawLandscapePosterUrl: String?,
    banner: String?,
): List<String> = listOf(
    poster,
    rawPosterUrl,
    landscapePoster,
    rawLandscapePosterUrl,
    banner,
).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
    .distinct()
    .take(5)

internal fun MetaPreview.voiceSearchArtworkUrls(): List<String> = voiceSearchArtworkUrls(
    poster = poster,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    rawLandscapePosterUrl = rawLandscapePosterUrl,
    banner = banner,
)

internal fun MetaPreview.voiceSearchReleaseYear(): Int? =
    voiceSearchReleaseYear(rawReleaseDate = rawReleaseDate, releaseInfo = releaseInfo)

/** Prefer the dedicated IMDb field, then accept only an explicitly IMDb-labelled external score. */
internal fun voiceSearchImdbRating(
    directRating: String?,
    externalRatings: List<com.nuvio.app.features.details.MetaExternalRating>,
): String? {
    val direct = directRating?.takeIf { formatVoiceSearchImdbRating(it) != null }
    if (direct != null) return direct
    return externalRatings.firstOrNull { it.source.contains("imdb", ignoreCase = true) }
        ?.value
        ?.takeIf { it.isFinite() && it in 0.0..10.0 }
        ?.toString()
}

internal fun MetaPreview.voiceSearchImdbRating(): String? =
    voiceSearchImdbRating(imdbRating, externalRatings)

internal fun MetaDetails.voiceSearchImdbRating(): String? =
    voiceSearchImdbRating(imdbRating, externalRatings)

/** IMDb ratings are only displayed when the existing metadata value is a real 0–10 score. */
internal fun formatVoiceSearchImdbRating(value: String?): String? {
    val rating = value?.trim()?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it in 0.0..10.0 }
        ?: return null
    val tenths = (rating * 10.0).roundToInt()
    val whole = tenths / 10
    val decimal = tenths % 10
    return "$whole.$decimal"
}
