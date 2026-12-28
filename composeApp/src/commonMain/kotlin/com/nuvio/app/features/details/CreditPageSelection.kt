package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Prefer real provider filmography, not a header-only result. A public fallback must
 * enforce its own credential/consent gate and may return only the existing local title.
 */
internal suspend fun <T> resolveCreditPage(
    preferProvider: Boolean,
    loadPreferred: suspend () -> T?,
    loadPublic: suspend () -> T?,
    hasTitles: (T) -> Boolean,
    mergePreferredHeader: (T, T) -> T = { fallback, _ -> fallback },
    ownerIsCurrent: () -> Boolean = { true },
): T? {
    if (!ownerIsCurrent()) return null
    val preferred = if (preferProvider) loadPreferred() else null
    currentCoroutineContext().ensureActive()
    if (!ownerIsCurrent()) return null
    if (preferred != null && hasTitles(preferred)) return preferred

    val fallback = loadPublic()
    currentCoroutineContext().ensureActive()
    if (!ownerIsCurrent()) return null
    return when {
        preferred == null -> fallback
        fallback == null || !hasTitles(fallback) -> preferred
        else -> mergePreferredHeader(fallback, preferred)
    }
}

private fun String?.nonBlank(): String? = this?.takeIf { it.isNotBlank() }

/** The fallback keeps its public source identity, titles and attribution; only fill richer facts. */
internal fun mergePreferredPersonCreditHeader(fallback: PersonDetail, preferred: PersonDetail): PersonDetail =
    fallback.copy(
        name = preferred.name.nonBlank() ?: fallback.name,
        biography = preferred.biography.nonBlank() ?: fallback.biography,
        birthday = preferred.birthday.nonBlank() ?: fallback.birthday,
        deathday = preferred.deathday.nonBlank() ?: fallback.deathday,
        placeOfBirth = preferred.placeOfBirth.nonBlank() ?: fallback.placeOfBirth,
        profilePhoto = preferred.profilePhoto.nonBlank() ?: fallback.profilePhoto,
        knownFor = preferred.knownFor.nonBlank() ?: fallback.knownFor,
    )

/** Keep the public header ID/rails so public results never enter TMDB pagination. */
internal fun mergePreferredEntityCreditHeader(
    fallback: TmdbEntityBrowseData,
    preferred: TmdbEntityBrowseData,
): TmdbEntityBrowseData =
    fallback.copy(header = fallback.header.copy(
        name = preferred.header.name.nonBlank() ?: fallback.header.name,
        logo = preferred.header.logo.nonBlank() ?: fallback.header.logo,
        originCountry = preferred.header.originCountry.nonBlank() ?: fallback.header.originCountry,
        secondaryLabel = preferred.header.secondaryLabel.nonBlank() ?: fallback.header.secondaryLabel,
        description = preferred.header.description.nonBlank() ?: fallback.header.description,
    ))

internal data class PersonCreditPageData(
    val person: PersonDetail,
    val providerOrderedKeys: List<String>? = null,
    val requiresAddonPermission: Boolean = false,
)

internal fun PersonDetail.hasFilmography(): Boolean =
    movieCredits.isNotEmpty() || tvCredits.isNotEmpty()

/** A full installed-addon filmography wins; otherwise retain its known header with verified fallback credits. */
internal suspend fun resolvePublicPersonCreditPage(
    loadAddon: suspend () -> PersonCreditPageData?,
    loadPublic: suspend () -> PersonDetail?,
    ownerIsCurrent: () -> Boolean,
    addonIsAllowed: () -> Boolean = { true },
): PersonCreditPageData? {
    if (!ownerIsCurrent()) return null
    val addon = if (addonIsAllowed()) loadAddon()?.copy(requiresAddonPermission = true) else null
    currentCoroutineContext().ensureActive()
    if (!ownerIsCurrent()) return null
    if (addon?.person?.hasFilmography() == true && addonIsAllowed()) return addon

    val public = loadPublic()
    currentCoroutineContext().ensureActive()
    if (!ownerIsCurrent()) return null
    return when {
        addon == null || !addonIsAllowed() -> public?.let { PersonCreditPageData(it) }
        public != null -> PersonCreditPageData(
            mergePreferredPersonCreditHeader(public, addon.person), requiresAddonPermission = true,
        )
        else -> addon
    }
}

/** Use exact accepted mixed order for installed addons; preserve existing native popularity otherwise. */
internal fun orderPersonCreditPage(
    credits: List<MetaPreview>,
    providerOrderedKeys: List<String>?,
): List<MetaPreview> {
    if (providerOrderedKeys == null) return credits.sortedByDescending { it.popularity ?: 0.0 }
    val remaining = credits.associateByTo(linkedMapOf()) { it.stableKey() }
    return buildList(credits.size) {
        providerOrderedKeys.forEach { key -> remaining.remove(key)?.let(::add) }
        addAll(remaining.values)
    }
}
