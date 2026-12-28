package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Reuse only the manifest results already completed when the preferred provider
 * is selected. Never extend the provider wait or change which route was chosen.
 * The input order is manifest priority, not the order requests completed.
 */
internal suspend fun mergeCompletedPresentationGaps(
    preferred: MetaDetails,
    attempts: List<Deferred<MetaDetails?>>,
    settings: TmdbSettings,
    isCurrent: () -> Boolean = { true },
): MetaDetails {
    currentCoroutineContext().ensureActive()
    if (!settings.enabled || !isCurrent() || !preferred.hasPresentationGaps(settings)) return preferred
    val ready = attempts.filter { it.isCompleted && !it.isCancelled }
    var result = preferred
    for (attempt in ready) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return preferred
        // A completed Deferred cannot suspend for another provider response.
        val alternative = try {
            attempt.await()
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }
        if (!isCurrent()) return preferred
        if (alternative != null && alternative !== preferred && preferred.isExactPresentationAlternative(alternative)) {
            result = result.fillPresentationGaps(alternative, settings)
            if (!result.hasPresentationGaps(settings)) break
        }
    }
    currentCoroutineContext().ensureActive()
    return if (isCurrent()) result else preferred
}

private val exactImdbPresentationId = Regex("tt[0-9]{7,10}")
private val exactTvdbPresentationId = Regex("[1-9][0-9]{0,9}")
private val exactTmdbPresentationRoute = Regex("tmdb:[1-9][0-9]{0,9}")

private fun String?.canonicalPresentationImdbId(): String? =
    this?.trim()?.lowercase()?.removePrefix("imdb:")?.takeIf(exactImdbPresentationId::matches)

private fun String?.canonicalPresentationTvdbId(): String? =
    this?.trim()?.lowercase()?.removePrefix("tvdb:")?.takeIf(exactTvdbPresentationId::matches)

private fun MetaDetails.isExactPresentationAlternative(other: MetaDetails): Boolean {
    if (id.isBlank() || id != other.id || !type.equals(other.type, ignoreCase = true)) return false
    fun conflicts(first: String?, second: String?, canonical: (String?) -> String?): Boolean {
        if (first.isNullOrBlank() || second.isNullOrBlank()) return false
        val left = canonical(first) ?: first.trim()
        val right = canonical(second) ?: second.trim()
        return !left.equals(right, ignoreCase = true)
    }
    if (conflicts(imdbId, other.imdbId, { it.canonicalPresentationImdbId() }) ||
        conflicts(tvdbId, other.tvdbId, { it.canonicalPresentationTvdbId() })
    ) return false
    // An explicitly conflicting IMDb hint cannot be hidden behind the same
    // route ID, including when only one provider supplied its IMDb field.
    val knownImdbIds = listOf(id, imdbId, other.imdbId)
        .mapNotNull { it.canonicalPresentationImdbId() }.distinct()
    val tvdbRoute = id.takeIf { it.startsWith("tvdb:", ignoreCase = true) }
    val knownTvdbIds = listOf(tvdbRoute, tvdbId, other.tvdbId)
        .mapNotNull { it.canonicalPresentationTvdbId() }.distinct()
    if (knownImdbIds.size > 1 || knownTvdbIds.size > 1) return false

    val series = type.equals("series", ignoreCase = true)
    val movieOrSeries = series || type.equals("movie", ignoreCase = true)
    // The same opaque/numeric addon-specific ID can identify unrelated titles
    // in different manifests. Require a global namespace or matching explicit
    // canonical external identities from both exact-type provider records.
    val publicRoute = id.canonicalPresentationImdbId() != null ||
        (movieOrSeries && exactTmdbPresentationRoute.matches(id.lowercase())) ||
        (series && tvdbRoute.canonicalPresentationTvdbId() != null)
    val commonImdb = imdbId.canonicalPresentationImdbId()?.let {
        it == other.imdbId.canonicalPresentationImdbId()
    } == true
    val commonTvdb = series && tvdbId.canonicalPresentationTvdbId()?.let {
        it == other.tvdbId.canonicalPresentationTvdbId()
    } == true
    return publicRoute || commonImdb || commonTvdb
}

private fun String?.safeAlternativeArtwork(): String? =
    normalizeHttpUrl(this)?.takeIf { it.startsWith("https://", ignoreCase = true) }

private val alternativeYouTubeId = Regex("[A-Za-z0-9_-]{11}")

private fun MetaTrailer.safeAlternativeTrailer(): MetaTrailer? {
    val safeUrl = if (url != null) {
        normalizeDirectTrailerUrl(url)?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return null
    } else {
        if (!site.equals("YouTube", ignoreCase = true) || !alternativeYouTubeId.matches(key)) return null
        null
    }
    return copy(url = safeUrl, thumbnail = thumbnail.safeAlternativeArtwork())
}

private fun MetaDetails.hasPresentationGaps(s: TmdbSettings): Boolean =
    (s.useArtwork && (poster.isNullOrBlank() || background.isNullOrBlank() || logo.isNullOrBlank())) ||
        (s.useBasicInfo && (name.isBlank() || description.isNullOrBlank() || releaseInfo.isNullOrBlank() ||
            imdbRating.isNullOrBlank() || genres.isEmpty())) ||
        (s.useDetails && (status.isNullOrBlank() || ageRating.isNullOrBlank() || runtime.isNullOrBlank() ||
            country.isNullOrBlank() || language.isNullOrBlank())) ||
        (s.useCredits && (director.isEmpty() || writer.isEmpty() || cast.isEmpty())) ||
        (s.useProductions && productionCompanies.isEmpty()) ||
        (s.useNetworks && networks.isEmpty()) || (s.useTrailers && trailers.isEmpty())

private fun MetaDetails.fillPresentationGaps(other: MetaDetails, s: TmdbSettings): MetaDetails {
    fun String?.fill(value: String?, enabled: Boolean): String? =
        if (enabled && isNullOrBlank()) value?.takeIf(String::isNotBlank) ?: this else this
    fun String?.fillArtwork(value: String?): String? =
        if (s.useArtwork && isNullOrBlank()) value.safeAlternativeArtwork() ?: this else this
    fun <T> List<T>.fill(values: List<T>, enabled: Boolean, cap: Int): List<T> =
        if (enabled && isEmpty()) values.take(cap) else this

    // Only the explicit IMDb rating field can supply this labelled value.
    val imdb = other.imdbRating?.trim()?.takeIf {
        it.toDoubleOrNull()?.let { rating -> rating.isFinite() && rating > 0.0 && rating <= 10.0 } == true
    }
    val updated = copy(
        name = if (s.useBasicInfo && name.isBlank()) other.name.takeIf(String::isNotBlank) ?: name else name,
        poster = poster.fillArtwork(other.poster),
        background = background.fillArtwork(other.background),
        logo = logo.fillArtwork(other.logo),
        description = description.fill(other.description, s.useBasicInfo),
        releaseInfo = releaseInfo.fill(other.releaseInfo, s.useBasicInfo),
        imdbRating = imdbRating.fill(imdb, s.useBasicInfo),
        genres = genres.fill(other.genres, s.useBasicInfo, 20),
        status = status.fill(other.status, s.useDetails),
        ageRating = ageRating.fill(other.ageRating, s.useDetails),
        runtime = runtime.fill(other.runtime, s.useDetails),
        country = country.fill(other.country, s.useDetails),
        language = language.fill(other.language, s.useDetails),
        director = director.fill(other.director, s.useCredits, 12),
        writer = writer.fill(other.writer, s.useCredits, 12),
        cast = if (s.useCredits && cast.isEmpty()) {
            other.cast.take(40).map { it.copy(photo = it.photo.safeAlternativeArtwork()) }
        } else cast,
        productionCompanies = if (s.useProductions && productionCompanies.isEmpty()) {
            other.productionCompanies.take(12).map { it.copy(logo = it.logo.safeAlternativeArtwork()) }
        } else productionCompanies,
        networks = if (s.useNetworks && networks.isEmpty()) {
            other.networks.take(12).map { it.copy(logo = it.logo.safeAlternativeArtwork()) }
        } else networks,
        trailers = if (s.useTrailers && trailers.isEmpty()) {
            other.trailers.asSequence().mapNotNull { it.safeAlternativeTrailer() }.take(20).toList()
        } else trailers,
    )
    // Deliberately do not borrow title IDs, episodes/streams, release availability,
    // links, recommendation/collection routes or provider attribution.
    return if (updated == this) this else updated
}
