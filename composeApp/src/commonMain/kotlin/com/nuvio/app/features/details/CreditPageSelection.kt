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
    val sourceIsCurrent: () -> Boolean = { true },
    val independentPublic: PersonDetail? = null,
    val publicPaging: PersonCreditPaging? = null,
    val initialPublicWindow: PersonCreditInitialWindow? = null,
)

internal fun PersonDetail.hasFilmography(): Boolean =
    movieCredits.isNotEmpty() || tvCredits.isNotEmpty()

internal enum class PublicCreditMedia(val type: String) {
    MOVIE("movie"), SERIES("series"),
}

internal fun PersonDetail.missingCreditMedia(): PublicCreditMedia? = when {
    movieCredits.isEmpty() && tvCredits.isNotEmpty() -> PublicCreditMedia.MOVIE
    tvCredits.isEmpty() && movieCredits.isNotEmpty() -> PublicCreditMedia.SERIES
    else -> null
}

/** Bridge a positive installed TMDB person ID via the already authorized
 * explicit-ID public lookup. Existing independent IDs cannot override or
 * contradict that result, and origin presentation remains local. */
internal suspend fun resolveMissingPersonCreditSource(
    source: CreditSource,
    personId: Int,
    resolve: suspend (CreditSource, Int) -> CreditSource,
): CreditSource? {
    if (personId <= 0) return null
    val mapped = resolve(source.copy(wikiId = null, mazeId = null), personId)
    val wiki = mapped.wikiId?.takeIf { it.matches(Regex("Q[1-9][0-9]{0,11}")) } ?: return null
    val maze = mapped.mazeId?.takeIf { it > 0 }
    if (mapped.mazeId != null && maze == null) return null
    if (source.wikiId != null && source.wikiId != wiki) return null
    if (source.mazeId != null && source.mazeId != maze) return null
    return source.copy(wikiId = wiki, mazeId = maze)
}

/** Preserve every admitted installed work and its exact route/order. Public data
 * may fill only an empty media category, never overwrite a populated bucket. */
private val exactPersonCreditImdb = Regex("tt[0-9]{7,10}")
internal fun MetaPreview.personCreditImdbId(): String? = id.removePrefix("imdb:").takeIf(exactPersonCreditImdb::matches)

private fun PersonCreditPageData.withMissingCredits(
    media: PublicCreditMedia,
    supplement: PersonCreditPageData?,
): PersonCreditPageData {
    if (supplement == null || person.missingCreditMedia() != media) return this
    val publicPerson = supplement.person
    val occupiedImdb = (person.movieCredits.asSequence() + person.tvCredits.asSequence())
        .mapNotNull(MetaPreview::personCreditImdbId).toSet()
    val publicCandidates = (if (media == PublicCreditMedia.MOVIE) publicPerson.movieCredits else publicPerson.tvCredits)
        .filter { it.type == media.type }
        .distinctBy { item -> item.personCreditImdbId()?.let { "${item.type}:$it" } ?: item.stableKey() }
    val additions = publicCandidates.filter { it.personCreditImdbId()?.let(occupiedImdb::contains) != true }
    val independent = when (media) {
        PublicCreditMedia.MOVIE -> publicPerson.copy(movieCredits = publicCandidates, tvCredits = emptyList(), mazePersonId = null)
        PublicCreditMedia.SERIES -> publicPerson.copy(movieCredits = emptyList(), tvCredits = publicCandidates)
    }
    if (additions.isEmpty()) return copy(independentPublic = independent, publicPaging = supplement.publicPaging)
    return copy(person = when (media) {
        PublicCreditMedia.MOVIE -> person.copy(movieCredits = additions)
        PublicCreditMedia.SERIES -> person.copy(tvCredits = additions, mazePersonId = publicPerson.mazePersonId)
    }, independentPublic = independent, publicPaging = supplement.publicPaging)
}

/** A populated category is not evidence that the whole filmography is complete. */
internal suspend fun resolvePublicPersonCreditPage(
    loadAddon: suspend () -> PersonCreditPageData?,
    loadPublic: suspend (PublicCreditMedia?) -> PersonCreditPageData?,
    ownerIsCurrent: () -> Boolean,
    addonIsAllowed: () -> Boolean = { true },
    onPartial: (PersonCreditPageData) -> Unit = {},
): PersonCreditPageData? {
    if (!ownerIsCurrent()) return null
    val addon = if (addonIsAllowed()) loadAddon()?.takeIf { it.sourceIsCurrent() }?.copy(requiresAddonPermission = true) else null
    currentCoroutineContext().ensureActive()
    if (!ownerIsCurrent()) return null
    if (addon?.person?.hasFilmography() == true && addonIsAllowed() && addon.sourceIsCurrent()) {
        val missing = addon.person.missingCreditMedia() ?: return addon
        onPartial(addon)
        currentCoroutineContext().ensureActive()
        if (!ownerIsCurrent()) return null
        if (!addonIsAllowed() || !addon.sourceIsCurrent()) return null
        val supplement = loadPublic(missing)
        currentCoroutineContext().ensureActive()
        if (!ownerIsCurrent()) return null
        // The supplement was requested for only the missing category, and cannot
        // represent a complete standalone replacement if installed consent changed.
        if (!addonIsAllowed()) return null
        if (!addon.sourceIsCurrent()) return supplement
        return addon.withMissingCredits(missing, supplement)
    }

    val public = loadPublic(null)
    currentCoroutineContext().ensureActive()
    if (!ownerIsCurrent()) return null
    return when {
        addon == null || !addonIsAllowed() || !addon.sourceIsCurrent() -> public
        public != null -> PersonCreditPageData(
            mergePreferredPersonCreditHeader(public.person, addon.person), requiresAddonPermission = true,
            sourceIsCurrent = addon.sourceIsCurrent, independentPublic = public.person, publicPaging = public.publicPaging,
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
