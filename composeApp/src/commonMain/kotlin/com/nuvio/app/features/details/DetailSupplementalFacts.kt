package com.nuvio.app.features.details

internal data class DetailSupplementalFacts(
    val genreText: String?,
    val awardsText: String?,
    val websiteUrl: String?,
)

private const val MAX_DETAIL_GENRES = 64
private const val MAX_DETAIL_GENRE_LENGTH = 128
private const val MAX_DETAIL_AWARDS_LENGTH = 8_192

private fun String.isSafeAdditionalInfoText(allowLineBreaks: Boolean): Boolean = none { char ->
    (char.code in 0..31 && (!allowLineBreaks || char !in "\t\n\r")) ||
        char.code in 127..159 || char.code in 0x202a..0x202e
}

private fun List<String>.displayableDetailGenres(): Sequence<String> =
    if (size > MAX_DETAIL_GENRES) emptySequence() else asSequence()
        .filter { it.length <= MAX_DETAIL_GENRE_LENGTH && it.isSafeAdditionalInfoText(allowLineBreaks = false) }
        .map(String::trim).filter(String::isNotEmpty).distinct()

private fun String?.displayableDetailAwards(): String? =
    this?.takeIf { it.length <= MAX_DETAIL_AWARDS_LENGTH && it.isSafeAdditionalInfoText(allowLineBreaks = true) }?.trim()?.takeIf(String::isNotEmpty)

/** Preserve supplied genre order and award text; never expose or auto-open an unvalidated website. */
internal fun detailSupplementalFacts(meta: MetaDetails, includeWebsite: Boolean = true): DetailSupplementalFacts =
    DetailSupplementalFacts(
        genreText = meta.genres.displayableDetailGenres().joinToString(" • ").takeIf(String::isNotEmpty),
        awardsText = meta.awards.displayableDetailAwards(),
        websiteUrl = if (includeWebsite) detailOfficialWebsiteUrl(meta.website) else null,
    )

internal fun hasDetailSupplementalFacts(meta: MetaDetails, includeWebsite: Boolean = true): Boolean =
    meta.genres.displayableDetailGenres().any() || meta.awards.displayableDetailAwards() != null ||
        (includeWebsite && detailOfficialWebsiteUrl(meta.website) != null)
