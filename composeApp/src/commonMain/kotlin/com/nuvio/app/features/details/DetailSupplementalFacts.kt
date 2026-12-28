package com.nuvio.app.features.details

internal data class DetailSupplementalFacts(
    val genreText: String?,
    val awardsText: String?,
    val websiteUrl: String?,
)

/** Preserve supplied genre order and award text; never expose or auto-open an unvalidated website. */
internal fun detailSupplementalFacts(meta: MetaDetails): DetailSupplementalFacts =
    DetailSupplementalFacts(
        genreText = meta.genres.asSequence().map(String::trim).filter(String::isNotEmpty).distinct()
            .joinToString(" • ").takeIf(String::isNotEmpty),
        awardsText = meta.awards?.trim()?.takeIf(String::isNotEmpty),
        websiteUrl = detailOfficialWebsiteUrl(meta.website),
    )

internal fun hasDetailSupplementalFacts(meta: MetaDetails): Boolean =
    meta.genres.any(String::isNotBlank) || !meta.awards.isNullOrBlank() || detailOfficialWebsiteUrl(meta.website) != null
