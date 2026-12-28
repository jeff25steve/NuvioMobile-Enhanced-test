package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.orderRatingsForDisplay

internal data class DetailOverallRatingPresentation(
    val nativeImdb: String?,
    val ratings: List<MetaExternalRating>,
)

/**
 * The model keeps addon acquisition separate from MDBList. Merge only for the existing
 * source-icon presentation; user settings and actual MDBList results take precedence.
 */
internal fun resolveDetailOverallRatings(
    rawImdb: String?,
    addonRatings: List<MetaExternalRating>,
    externalRatings: List<MetaExternalRating>,
    showOverallRatings: Boolean,
    allowAddonRatings: Boolean,
    isMdbListActive: Boolean,
    enabledMdbSources: Set<String>,
    order: List<String>,
): DetailOverallRatingPresentation {
    val imdb = MdbListMetadataService.PROVIDER_IMDB
    fun allowedSource(source: String): Boolean =
        source in MdbListMetadataService.PROVIDER_PRIORITY_ORDER &&
            (!isMdbListActive || source in enabledMdbSources)

    val actual = if (isMdbListActive) externalRatings.filter { allowedSource(it.source) && it.value.isFinite() }
        else emptyList()
    val actualSources = actual.mapTo(mutableSetOf()) { it.source }
    val raw = detailImdbRatingText(rawImdb, showOverallRatings && allowedSource(imdb))
        ?.takeUnless { imdb in actualSources }
    val addon = if (showOverallRatings && allowAddonRatings) {
        addonRatings.filter { rating ->
            allowedSource(rating.source) && rating.value.isFinite() && rating.source !in actualSources &&
                (isMdbListActive || raw == null || rating.source != imdb)
        }.distinctBy { it.source }
    } else emptyList()
    val native = raw?.takeUnless { isMdbListActive && addon.any { it.source == imdb } }
    return DetailOverallRatingPresentation(
        nativeImdb = native,
        ratings = orderRatingsForDisplay(actual + addon, order),
    )
}

