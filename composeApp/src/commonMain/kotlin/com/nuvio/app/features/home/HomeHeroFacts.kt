package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating

/**
 * Only the title facts consumed by Home's hero presentation and its existing
 * rating lookup. Never keep episode lists, embedded streams, related titles,
 * artwork collections, cast or other detail-only graphs in the Home cache.
 */
internal data class HomeHeroFacts(
    val id: String,
    val type: String,
    val name: String,
    val imdbId: String?,
    val description: String?,
    val releaseInfo: String?,
    val lastAirDate: String?,
    val status: String?,
    val logo: String?,
    val genres: List<String>,
    val imdbRating: String?,
    val runtime: String?,
    val ageRating: String?,
    val language: String?,
    val addonRatings: List<MetaExternalRating>,
) {
    // MdbListMetadataService admits and requests ratings using id, imdbId
    // and type; its API returns a MetaDetails copy, of which Home needs only
    // externalRatings. Construct this minimal transient input when necessary.
    fun ratingLookupMeta(): MetaDetails = MetaDetails(id, type, name, imdbId = imdbId)
}

internal fun MetaDetails.toHomeHeroFacts(): HomeHeroFacts = HomeHeroFacts(
    id = id,
    type = type,
    name = name,
    imdbId = imdbId,
    description = description,
    releaseInfo = releaseInfo,
    lastAirDate = lastAirDate,
    status = status,
    logo = logo,
    genres = genres.toList(),
    imdbRating = imdbRating,
    runtime = runtime,
    ageRating = ageRating,
    language = language,
    addonRatings = addonRatings.toList(),
)
