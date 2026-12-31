package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey

internal enum class PersonFilmographyKind { All, Movies, Series }

internal fun personFilmographyCredits(movieCredits: List<MetaPreview>, tvCredits: List<MetaPreview>): List<MetaPreview> =
    (movieCredits + tvCredits).distinctBy(MetaPreview::stableKey)

/** Filter only already-admitted credit membership; never infer a kind from display text. */
internal class PersonFilmographyProjection(
    val allCredits: List<MetaPreview>,
    private val movieKeys: Set<String>,
    private val seriesKeys: Set<String>,
) {
    val canFilter: Boolean get() = movieKeys.isNotEmpty() && seriesKeys.isNotEmpty()

    fun effective(requested: PersonFilmographyKind, allowUnloaded: Boolean = false): PersonFilmographyKind =
        if (canFilter || allowUnloaded) requested else PersonFilmographyKind.All

    fun select(kind: PersonFilmographyKind): List<MetaPreview> = filterRail(allCredits, kind)

    /** Keep the existing rail's provider/date ordering and exact preview objects. */
    fun filterRail(rail: List<MetaPreview>, kind: PersonFilmographyKind, allowUnloaded: Boolean = false): List<MetaPreview> =
        when (effective(kind, allowUnloaded)) {
            PersonFilmographyKind.All -> rail
            PersonFilmographyKind.Movies -> rail.filter { it.stableKey() in movieKeys }
            PersonFilmographyKind.Series -> rail.filter { it.stableKey() in seriesKeys }
        }
}

internal fun personFilmographyProjection(
    movieCredits: List<MetaPreview>,
    tvCredits: List<MetaPreview>,
): PersonFilmographyProjection {
    val movieKeys = movieCredits.mapTo(mutableSetOf(), MetaPreview::stableKey)
    val seriesKeys = tvCredits.mapTo(mutableSetOf(), MetaPreview::stableKey)
    // An identical typed identity supplied under both categories remains available
    // in All, but neither narrow view should guess which supplied category is right.
    return PersonFilmographyProjection(
        allCredits = personFilmographyCredits(movieCredits, tvCredits),
        movieKeys = movieKeys - seriesKeys,
        seriesKeys = seriesKeys - movieKeys,
    )
}
