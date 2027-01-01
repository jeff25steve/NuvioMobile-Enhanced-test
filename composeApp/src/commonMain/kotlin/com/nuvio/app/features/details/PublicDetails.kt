package com.nuvio.app.features.details

import com.nuvio.app.core.poster.reapplyCustomPosterUrl
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettings
import io.ktor.http.decodeURLPart
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.*
import kotlin.time.Instant
import kotlin.math.roundToInt

private val publicId = Regex("tt[0-9]{7,10}")
private val tvdbSeries = Regex("tvdb:[1-9][0-9]{0,9}")
private val entityId = Regex("Q[0-9]+")

private fun String.exactImdbTitle(): String? =
    trim().removePrefix("imdb:").takeIf(publicId::matches)

// Never guess from a title, an episode suffix, or inconsistent catalogue and provider identities.
internal fun MetaDetails.publicTitleId(requestId: String): String? =
    listOfNotNull(id, imdbId, requestId).mapNotNull { it.exactImdbTitle() }.distinct().singleOrNull()

// Only bridge a series when both sides agree. Do not recover from an IMDb
// disagreement by silently switching namespaces or stripping episode suffixes.
internal fun MetaDetails.publicTvdbTitle(requestId: String): String? {
    if (type != "series" || !imdbId.isNullOrBlank()) return null
    val ids = listOf(id.trim(), requestId.trim())
    if (ids.any { it.startsWith("tt") || it.startsWith("imdb:") || it.startsWith("tmdb:") }) return null
    val explicit = ids.filter { it.startsWith("tvdb:") }
    if (explicit.isEmpty() && (id != requestId || ':' in id)) return null
    return (explicit + listOfNotNull(tvdbId?.trim()?.let { "tvdb:$it" }))
        .distinct().singleOrNull()?.takeIf(tvdbSeries::matches)
}

internal fun mazeLookupParameter(id: String): String? = when {
    publicId.matches(id) -> "imdb=$id"
    tvdbSeries.matches(id) -> "thetvdb=${id.substringAfter(':')}"
    else -> null
}

private fun JsonObject.text(key: String) =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it.length <= 512 }

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.rows(key: String) = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
private fun JsonObject.number(key: String) = text(key)?.toIntOrNull()?.takeIf { it > 0 }

private fun JsonObject.summary() = (this["summary"] as? JsonPrimitive)?.contentOrNull
    ?.takeIf { it.length <= 8_192 }
    ?.replace("</p>", " ")?.replace(markup, "")?.replace("&amp;", "&")
    ?.replace("&quot;", "\"")?.replace("&#39;", "'")?.trim()?.takeIf(String::isNotBlank)

private fun JsonObject.image(size: String = "original"): String? {
    val image = obj("image") ?: return null
    return listOf(size, "medium", "original").firstNotNullOfOrNull { key ->
        image.text(key)?.takeIf { it.startsWith("https://static.tvmaze.com/uploads/") }
    }
}

private fun MetaPerson.conflictsWith(other: MetaPerson): Boolean =
    (tmdbId != null && other.tmdbId != null && tmdbId != other.tmdbId) ||
        (wikiId != null && other.wikiId != null && wikiId != other.wikiId) ||
        (mazeId != null && other.mazeId != null && mazeId != other.mazeId)

private fun MetaPerson.sharesIdentity(other: MetaPerson): Boolean =
    (tmdbId != null && tmdbId == other.tmdbId) ||
        (wikiId != null && wikiId == other.wikiId) ||
        (mazeId != null && mazeId == other.mazeId)

/** A repeated name with different or unproven identities is not a single credit. */
private fun List<MetaPerson>.uniqueCastIdentity(): MetaPerson? {
    val distinct = distinct()
    val first = distinct.firstOrNull() ?: return null
    if (distinct.mapNotNull { it.tmdbId }.distinct().size > 1 ||
        distinct.mapNotNull { it.wikiId }.distinct().size > 1 ||
        distinct.mapNotNull { it.mazeId }.distinct().size > 1
    ) return null
    return first.takeIf { distinct.all { it == first || first.sharesIdentity(it) } }
}

private val castWikiIdentity = Regex("Q[1-9][0-9]{0,11}")

private fun MetaPerson.castIdentityKeys(): List<Pair<String, String>> = buildList {
    tmdbId?.takeIf { it > 0 }?.let { add("tmdb" to it.toString()) }
    wikiId?.takeIf(castWikiIdentity::matches)?.let { add("wiki" to it) }
    mazeId?.takeIf { it > 0 }?.let { add("maze" to it.toString()) }
}

private fun List<MetaPerson>.fillCast(people: List<MetaPerson>): List<MetaPerson> {
    if (people.isEmpty()) return this
    val existingNames = groupingBy { it.name.trim().lowercase() }.eachCount()
    val byName = people.groupBy { it.name.trim().lowercase() }
    val byIdentity = buildMap<Pair<String, String>, MutableList<MetaPerson>> {
        people.forEach { person ->
            person.castIdentityKeys().forEach { key -> getOrPut(key) { mutableListOf() }.add(person) }
        }
    }
    val existingKeys = map { it.castIdentityKeys() }
    val existingIdentities = existingKeys.flatten().toSet()
    val matches = mapIndexed { index, person ->
        val name = person.name.trim().lowercase()
        // Explicit shared identity is stronger than a localized display label.
        val exact = existingKeys[index].flatMap { byIdentity[it].orEmpty() }.distinct()
        if (exact.isNotEmpty()) exact.takeUnless { records -> records.any(person::conflictsWith) }?.uniqueCastIdentity()
        else if (existingNames[name] == 1) byName[name].orEmpty().uniqueCastIdentity()?.takeUnless(person::conflictsWith)
        else null
    }
    val matchKeys = matches.map { it?.castIdentityKeys().orEmpty() }
    val matchCounts = matchKeys.flatten().groupingBy { it }.eachCount()
    val result = mapIndexed { index, person ->
        val other = matches[index]
        val exact = matchKeys[index].any { it in existingKeys[index] }
        // A name-only row cannot claim an identity held by another retained
        // credit, or one that would be assigned to multiple unproven aliases.
        val ambiguous = !exact && matchKeys[index].any {
            it in existingIdentities || (matchCounts[it] ?: 0) > 1
        }
        if (other == null || ambiguous) person else person.copy(
            role = person.role?.takeIf(String::isNotBlank) ?: other.role?.takeIf(String::isNotBlank) ?: person.role,
            photo = person.photo?.takeIf(String::isNotBlank) ?: other.photo?.takeIf(String::isNotBlank) ?: person.photo,
            tmdbId = person.tmdbId ?: other.tmdbId,
            wikiId = person.wikiId ?: other.wikiId,
            mazeId = person.mazeId ?: other.mazeId,
        )
    }.toMutableList()
    val retained = result.flatMap { it.castIdentityKeys() }.toMutableSet()
    for ((name, candidates) in byName) {
        if (result.size >= 40) break
        if (name !in existingNames) candidates.uniqueCastIdentity()?.let { candidate ->
            val keys = candidate.castIdentityKeys()
            if (keys.none(retained::contains)) {
                result.add(candidate)
                retained.addAll(keys)
            }
        }
    }
    return result
}

private val episodeSpaces = Regex("[\\s\u00a0]+")

private fun String.episodeKey() = trim().replace('’', '\'').replace(episodeSpaces, " ")

private fun String?.broadcastInstant(): Instant? {
    if (this == null || length !in 17..40 || 'T' !in this) return null
    // Date-only releases are frequently padded to UTC midnight.
    return runCatching { Instant.parse(this) }.getOrNull()?.takeUnless { it.epochSeconds % 86400L == 0L }
}

private fun String?.broadcastDay(): LocalDate? {
    if (this == null || (length != 10 && broadcastInstant() == null)) return null
    return runCatching { LocalDate.parse(take(10)) }.getOrNull()
}

// Built lazily only for mismatches. Neither side may reuse a title or a
// broadcast instant as evidence for two different episodes.
private class EpisodeAlignment(
    videos: List<MetaVideo>,
    rows: List<JsonObject>,
    observations: List<JsonObject>,
) {
    // Conflicting slots cannot be matched, but still count as evidence against uniqueness.
    private val remoteNames = observations.groupingBy { it.number("season") to it.text("name")?.episodeKey()?.lowercase() }.eachCount()
    private val byName = rows.groupBy { it.number("season") to it.text("name")?.episodeKey()?.lowercase() }
    private val names = videos.groupingBy { it.season to it.title.episodeKey().lowercase() }.eachCount()
    private val slots = videos.groupingBy { it.season to it.episode }.eachCount()
    private val localTimes = videos.groupingBy { it.released.broadcastInstant() }.eachCount()
    private val remoteTimes = observations.groupingBy { it.text("airstamp").broadcastInstant() }.eachCount()

    fun match(video: MetaVideo, numbered: JsonObject?): JsonObject? {
        val season = video.season?.takeIf { it > 0 } ?: return null
        if ((video.episode ?: 0) <= 0 || slots[season to video.episode] != 1) return null
        val title = video.title.episodeKey().lowercase()
        val key = season to title
        val named = byName[key]
        if (named != null || key in remoteNames) {
            val row = named?.singleOrNull() ?: return null
            val date = video.released.broadcastDay() ?: return null
            if (remoteNames[key] != 1 || names[key] != 1 || title.isBlank() || row.text("airdate").broadcastDay() != date) return null
            return row
        }
        // A localized name may differ. Never infer a translation from the day alone.
        val instant = video.released.broadcastInstant() ?: return null
        val otherTitle = numbered?.text("name")?.episodeKey()?.lowercase() ?: return null
        if (names.containsKey(season to otherTitle)) return null
        return numbered.takeIf {
            localTimes[instant] == 1 && remoteTimes[instant] == 1 &&
                it.text("airstamp").broadcastInstant() == instant
        }
    }
}

private fun JsonObject.uniqueEpisodes(): Map<Pair<Int, Int>, JsonObject?> = buildMap {
    for (row in rows("episodes")) {
        val season = row.number("season") ?: continue
        val number = row.number("number") ?: continue
        val slot = season to number
        // Conflicting records are ambiguous even if the last title happens to match.
        put(slot, if (containsKey(slot) && get(slot) != row) null else row)
    }
}

internal fun MetaDetails.withMazeDetails(
    body: String,
    expected: String,
    s: TmdbSettings,
    expectedShowId: Int? = null,
): MetaDetails {
    val show = Json.parseToJsonElement(body) as? JsonObject ?: return this
    return withMazeDetails(show, expected, s, expectedShowId)
}

// A TVDB lookup can unlock IMDb-only sources, but the redirect alone is not proof.
// The derived ID stays local to this request and never replaces an add-on route.
internal fun MetaDetails.mazeImdbBridge(expected: String, number: Int, show: JsonObject): String? {
    if (!tvdbSeries.matches(expected) || publicTvdbTitle(expected) != expected || show.number("id") != number) return null
    val external = show.obj("externals") ?: return null
    if (external.text("thetvdb") != expected.substringAfter(':')) return null
    return external.text("imdb")?.takeIf(publicId::matches)
}

internal fun MetaDetails.withMazeDetails(
    show: JsonObject,
    expected: String,
    s: TmdbSettings,
    expectedShowId: Int?,
): MetaDetails {
    val showId = show.number("id") ?: return this
    if (!s.enabled || type != "series" || (expectedShowId != null && expectedShowId != showId)) return this
    val external = show.obj("externals") ?: return this
    if (tvdbSeries.matches(expected)) {
        if (external.text("thetvdb") != expected.substringAfter(':') || publicTvdbTitle(expected) != expected) return this
    } else if (!publicId.matches(expected) || external.text("imdb") != expected || publicTitleId(expected) != expected) return this
    val data = show.obj("_embedded") ?: JsonObject(emptyMap())
    val people = if (!s.useCredits) emptyList() else data.rows("cast").take(40).mapNotNull { credit ->
        val person = credit.obj("person") ?: return@mapNotNull null
        MetaPerson(
            person.text("name") ?: return@mapNotNull null,
            credit.obj("character")?.text("name"),
            person.image("medium"),
            mazeId = person.number("id"),
        )
    }
    val service = show.obj("network") ?: show.obj("webChannel")
    val posters = if (!s.useSeasonPosters) seasonPosters else data.rows("seasons").mapNotNull { season ->
        val n = season.number("number") ?: return@mapNotNull null
        season.image()?.let { n to it }
    }.toMap() + seasonPosters
    val episodes = if (!s.useEpisodes && !s.useEpisodeRatings) emptyMap() else
        data.uniqueEpisodes()
    val alignment by lazy(LazyThreadSafetyMode.NONE) {
        EpisodeAlignment(
            videos,
            episodes.values.filterNotNull(),
            data.rows("episodes").filter { it.number("season") != null && it.number("number") != null }.distinct(),
        )
    }
    fun String?.fillMissing(value: String?, enabled: Boolean): String? =
        if (enabled && isNullOrBlank()) value?.takeIf(String::isNotBlank) ?: this else this
    val typicalRuntime = show.number("averageRuntime")?.takeIf { it <= 1440 }
        ?: show.number("runtime")?.takeIf { it <= 1440 }
    val premiereYear = show.text("premiered")?.takeIf { it.length == 10 }
        ?.let { runCatching { LocalDate.parse(it).year }.getOrNull() }
        ?.takeIf { it in 1000..9999 }?.toString()
    fun showText(key: String): String? =
        show.text(key)?.takeIf { (show[key] as? JsonPrimitive)?.isString == true }
    val summary = show.summary()?.takeIf { (show["summary"] as? JsonPrimitive)?.isString == true }
    val updated = copy(
        description = description.fillMissing(summary, s.useBasicInfo),
        poster = if (s.useArtwork && poster.isNullOrBlank()) show.image() ?: poster else poster,
        status = status.fillMissing(showText("status"), s.useDetails),
        language = language.fillMissing(showText("language"), s.useDetails),
        runtime = runtime.fillMissing(typicalRuntime?.let { "$it min" }, s.useBasicInfo || s.useDetails),
        releaseInfo = releaseInfo.fillMissing(premiereYear, s.useBasicInfo),
        genres = genres.ifEmpty {
            if (s.useBasicInfo) (show["genres"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull
                    ?.trim()?.takeIf { name -> name.isNotEmpty() && name.length <= 512 }
            }.distinctBy { it.lowercase() }.take(20) else emptyList()
        },
        cast = cast.fillCast(people),
        networks = networks.ifEmpty {
            listOfNotNull(service?.text("name")?.takeIf { s.useNetworks }?.let { MetaCompany(it) })
        },
        seasonPosters = posters,
        videos = if (episodes.isEmpty()) videos else videos.map { video ->
            if (video.season == null || video.episode == null) return@map video
            val slot = video.season to video.episode
            val numbered = episodes[slot]
            if (numbered == null && slot in episodes) return@map video
            val episode = if (numbered != null && video.title.episodeKey().equals(numbered.text("name")?.episodeKey(), ignoreCase = true)) {
                numbered
            } else {
                if (video.released.isNullOrBlank()) return@map video
                alignment.match(video, numbered) ?: return@map video
            }
            video.copy(
                overview = if (s.useEpisodes && video.overview.isNullOrBlank()) episode.summary() ?: video.overview else video.overview,
                runtime = video.runtime ?: episode.number("runtime").takeIf { s.useEpisodes },
                thumbnail = if (s.useEpisodes && video.thumbnail.isNullOrBlank()) episode.image() ?: video.thumbnail else video.thumbnail,
                rating = video.rating ?: episode.obj("rating")?.text("average")?.toDoubleOrNull()
                    ?.takeIf { s.useEpisodeRatings && it > 0 && it <= 10 },
            )
        },
    )
    // The artwork route may be the only useful result from a verified show.
    // Keep that identity even when all other requested fields were already filled.
    return if (updated != this || (updated.needsSeriesGallery(s) && tvMazeShowId != showId)) {
        updated.copy(tvMazeShowId = showId)
    } else this
}

private fun JsonObject.value(key: String) = obj(key)?.text("value")
private fun JsonObject.label(key: String) = value(key)?.takeUnless(entityId::matches)
private fun JsonObject.wikiEntityId(key: String): String? = value(key)
    ?.removePrefix("http://www.wikidata.org/entity/")
    ?.removePrefix("https://www.wikidata.org/entity/")?.takeIf(entityId::matches)

private val labelSpaces = Regex("[\\s\u00a0]+")

private fun artworkKey(kind: String, label: String) =
    kind to label.trim().lowercase().replace(labelSpaces, " ")

// Public ID matches, not title searches. Match TMDB's setting categories and fill
// only gaps: a movie's duration is not a series episode runtime.
internal fun MetaDetails.needsPublicGenres(s: TmdbSettings): Boolean =
    s.enabled && s.useBasicInfo && genres.isEmpty()

internal fun MetaDetails.needsPublicLanguage(s: TmdbSettings): Boolean =
    s.enabled && s.useDetails && language.isNullOrBlank()

internal fun MetaDetails.needsPublicCountry(s: TmdbSettings): Boolean =
    s.enabled && s.useDetails && country.isNullOrBlank()

internal fun MetaDetails.needsPublicMovieRuntime(s: TmdbSettings): Boolean =
    s.enabled && s.useDetails && type == "movie" && runtime.isNullOrBlank()

internal fun MetaDetails.needsPublicMovieRelease(s: TmdbSettings): Boolean =
    s.enabled && s.useBasicInfo && type == "movie" && releaseInfo.isNullOrBlank()

private fun JsonObject.publicMovieRuntimeMinutes(): Int? {
    val amount = value("runtimeAmount")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return null
    val unit = value("runtimeUnit") ?: return null
    val minutes = when (unit) {
        "http://www.wikidata.org/entity/Q7727", "https://www.wikidata.org/entity/Q7727" -> amount
        "http://www.wikidata.org/entity/Q11574", "https://www.wikidata.org/entity/Q11574" -> amount / 60.0
        "http://www.wikidata.org/entity/Q25235", "https://www.wikidata.org/entity/Q25235" -> amount * 60.0
        else -> return null
    }
    // Never display an overflow, whole-series length or absent quantity as a movie runtime.
    return minutes.takeIf { it.isFinite() && it in 1.0..1440.0 }?.roundToInt()
}

internal fun MetaDetails.withWikiDetails(
    body: String,
    expected: String,
    s: TmdbSettings,
    pictures: MutableMap<Pair<String, String>, String> = mutableMapOf(),
): MetaDetails {
    val data = Json.parseToJsonElement(body) as? JsonObject ?: return this
    return withWikiDetails(data, expected, s, pictures)
}

internal fun MetaDetails.withWikiDetails(
    data: JsonObject,
    expected: String,
    s: TmdbSettings,
    pictures: MutableMap<Pair<String, String>, String>,
): MetaDetails {
    val rows = data.obj("results")?.rows("bindings") ?: return this
    if (!s.enabled) return this
    val item = rows.mapNotNull { it.value("item") }.distinct().singleOrNull() ?: return this
    val groups = rows.groupBy { it.value("kind") }
    fun titleFacts(kind: String) = if (publicTitleId(expected) == expected) {
        groups[kind].orEmpty().filter { it.value("item") == item }
    } else emptyList()
    // Match by entity kind as well as name. Never treat a SPARQL URI as a fetch destination.
    val identities = mutableMapOf<Pair<String, String>, String>()
    val existingArtworkIds = mutableMapOf<Pair<String, String>, MutableList<String?>>()
    val knownArtworkKeys = mutableMapOf<Pair<String, String>, MutableList<Pair<String, String>>>()
    fun rememberArtworkIdentity(kind: String, name: String, id: String?) {
        val key = artworkKey(kind, name)
        existingArtworkIds.getOrPut(key) { mutableListOf() }.add(id)
        id?.takeIf(castWikiIdentity::matches)?.let {
            knownArtworkKeys.getOrPut(kind to it) { mutableListOf() }.add(key)
        }
    }
    cast.forEach { rememberArtworkIdentity("cast", it.name, it.wikiId) }
    networks.forEach { rememberArtworkIdentity("network", it.name, it.wikiId) }
    productionCompanies.forEach { rememberArtworkIdentity("studio", it.name, it.wikiId) }
    val visibleKeysByEntity = mutableMapOf<Pair<String, String>, Pair<String, String>>()
    val ambiguousVisibleEntities = mutableSetOf<Pair<String, String>>()
    for (row in rows) {
        val kind = row.value("kind") ?: continue
        if (kind != "cast" && kind != "network" && kind != "studio") continue
        val entity = row.wikiEntityId("entity")?.takeIf(castWikiIdentity::matches) ?: continue
        val entityKey = kind to entity
        val knownKeys = knownArtworkKeys[entityKey].orEmpty()
        if (knownKeys.size > 1) {
            knownKeys.forEach(pictures::remove)
            continue
        }
        // Recover the existing credit's artwork through its exact public identity
        // even when Wikidata supplies a different localized label.
        val key = knownKeys.singleOrNull() ?: row.label("entityLabel")?.let { artworkKey(kind, it) } ?: continue
        val existingIds = existingArtworkIds[key].orEmpty()
        // Artwork is keyed by visible name. Never attach one entity's picture
        // to multiple same-named credits or to a conflicting known identity.
        if (existingIds.size > 1) {
            pictures.remove(key)
            continue
        }
        if (existingIds.singleOrNull()?.let { it != entity } == true) continue
        if (key in existingArtworkIds) {
            val first = visibleKeysByEntity.getOrPut(entityKey) { key }
            if (first != key) {
                ambiguousVisibleEntities.add(entityKey)
                pictures.remove(first)
            }
            if (entityKey in ambiguousVisibleEntities) {
                pictures.remove(key)
                continue
            }
        }
        if (identities.getOrPut(key) { entity } != entity) {
            // Remember ambiguity even if a later row repeats the first entity.
            identities[key] = ""
            pictures.remove(key)
            continue
        }
        val picture = row.value("picture") ?: continue
        if (!picture.startsWith("https://commons.wikimedia.org/wiki/Special:FilePath/") &&
            !picture.startsWith("http://commons.wikimedia.org/wiki/Special:FilePath/")) continue
        val file = picture.substringAfter("commons.wikimedia.org/wiki/Special:FilePath/", "").decodeURLPart()
            .replace('_', ' ').takeIf { it.length in 1..160 && '|' !in it && '/' !in it } ?: continue
        if (key !in pictures) pictures[key] = file
    }
    fun names(key: String) = groups[key].orEmpty().mapNotNull { it.label("entityLabel") }.distinct().take(12)
    val castRows = groups["cast"].orEmpty()
    // Grouped public credits carry an optional verified cast billing order.
    // The label service need not preserve subquery order; older cached
    // responses without that field keep their current order.
    fun JsonObject.castOrder(): Int? = value("castOrder")?.toIntOrNull()?.takeIf { it in 1..999_999 }
    val orderedCast = if (s.useCredits && castRows.any { it.castOrder() != null }) {
        castRows.sortedBy { it.castOrder() ?: Int.MAX_VALUE }
    } else castRows
    val people = if (!s.useCredits) emptyList() else orderedCast.mapNotNull { row ->
        val id = row.wikiEntityId("entity") ?: return@mapNotNull null
        row.label("entityLabel")?.let { MetaPerson(it, row.value("character") ?: row.label("roleLabel"), wikiId = id) }
    }
    fun companies(items: List<MetaCompany>, kind: String, enabled: Boolean): List<MetaCompany> {
        if (!enabled) return items
        fun labelKey(name: String) = artworkKey(kind, name).second
        val rows = groups[kind].orEmpty()
        val verified = rows.groupBy { it.label("entityLabel")?.let(::labelKey) }
            .mapNotNull { (label, records) ->
                if (label == null) return@mapNotNull null
                val ids = records.map { it.wikiEntityId("entity")?.takeIf(castWikiIdentity::matches) }
                if (ids.any { it == null }) {
                    // A malformed same-label row cannot make another row's
                    // name-only artwork authoritative. Exact existing Wiki
                    // IDs retain their separately verified artwork path.
                    val key = kind to label
                    if (existingArtworkIds[key].orEmpty().singleOrNull()?.takeIf(castWikiIdentity::matches) == null)
                        pictures.remove(key)
                    return@mapNotNull null
                }
                label to ids.filterNotNull().distinct()
            }.toMap()
        val existingNames = items.groupingBy { labelKey(it.name) }.eachCount()
        val usedIds = items.mapNotNullTo(mutableSetOf()) { it.wikiId }
        val result = items.map { company ->
            if (company.wikiId != null || existingNames[labelKey(company.name)] != 1) company else {
                val id = verified[labelKey(company.name)]?.singleOrNull()
                if (id != null && usedIds.add(id)) company.copy(wikiId = id) else company
            }
        }.toMutableList()
        // The existing provider remains first and is never truncated. Add only
        // verified distinct entities up to the existing public 12-item cap.
        // Distinct exact public IDs may share one display label. Preserve
        // their original response order, but never infer which existing
        // provider namesake they belong to. Name-keyed artwork remains
        // unavailable when two admitted entities share that label.
        for (row in rows) {
            if (result.size >= 12) break
            val name = row.label("entityLabel") ?: continue
            val key = labelKey(name)
            if (key in existingNames || key !in verified) continue
            val id = row.wikiEntityId("entity")?.takeIf(castWikiIdentity::matches) ?: continue
            if (usedIds.add(id)) result.add(MetaCompany(name, wikiId = id))
        }
        return result
    }
    val series = if (!s.useCollections || collectionItems.isNotEmpty() || type != "movie") null else
        groups["film"].orEmpty().groupBy { it.value("series") }.mapNotNull { (seriesId, films) ->
            if (seriesId == null) return@mapNotNull null
            val title = films.first().label("seriesLabel") ?: return@mapNotNull null
            val ambiguous = films.groupBy { it.value("entity") }.filterValues { records ->
                records.mapNotNull { it.value("code") }.distinct().size > 1
            }.keys
            val items = films.groupBy { it.value("code") }.mapNotNull film@{ (code, rows) ->
                if (code == null || !publicId.matches(code)) return@film null
                val entities = rows.mapNotNull { it.value("entity") }.distinct()
                if (entities.size > 1 || entities.any { it in ambiguous }) return@film null
                val entity = entities.singleOrNull()
                if (entity != null && (entity == rows.first().value("item")) != (code == expected)) return@film null
                val release = rows.firstPublicRelease() ?: return@film null
                val name = rows.firstNotNullOfOrNull { it.label("entityLabel") } ?: return@film null
                MetaPreview(code, "movie", name, poster = "https://images.metahub.space/poster/medium/$code/img",
                    releaseInfo = release.year, rawReleaseDate = release.day)
            }.sortedWith(compareBy<MetaPreview> { it.releaseInfo }.thenBy { it.rawReleaseDate }.thenBy { it.id })
            if (items.size < 2 || items.none { it.id == expected }) return@mapNotNull null
            title to items
        }.minByOrNull { it.second.size }
    val publicGenres = if (needsPublicGenres(s)) {
        titleFacts("genre").mapNotNull { it.label("entityLabel") }
            .distinctBy(String::lowercase).sortedBy(String::lowercase).take(12)
    } else emptyList()
    val publicRuntime = if (needsPublicMovieRuntime(s)) {
        titleFacts("runtime").map { it.publicMovieRuntimeMinutes() }.distinct().singleOrNull()
    } else null
    val publicRelease = if (needsPublicMovieRelease(s)) {
        titleFacts("titleRelease").map { row ->
            row.value("releaseYear")?.takeIf { it.length == 4 && it.toIntOrNull() in 1000..9999 }
        }.distinct().singleOrNull()
    } else null
    return copy(
        genres = publicGenres.ifEmpty { genres },
        runtime = publicRuntime?.let { "${it}m" } ?: runtime,
        releaseInfo = publicRelease ?: releaseInfo,
        director = if (s.useCredits && director.isEmpty()) names("director") else director,
        writer = if (s.useCredits && writer.isEmpty()) names("writer") else writer,
        cast = if (!s.useCredits) cast else cast.fillCast(people),
        productionCompanies = companies(productionCompanies, "studio", s.useProductions),
        networks = companies(networks, "network", s.useNetworks),
        language = if (needsPublicLanguage(s)) names("language").joinToString().takeIf(String::isNotEmpty) ?: language else language,
        country = if (needsPublicCountry(s)) names("country").joinToString().takeIf(String::isNotEmpty) ?: country else country,
        collectionName = series?.first ?: collectionName,
        collectionItems = series?.second ?: collectionItems,
    )
}

// Keep addon routing and custom posters intact. Only use catalogues already loaded for this profile.
internal fun MetaDetails.withLocalRelated(
    candidates: Sequence<MetaPreview>,
    verifiedImdbId: String? = null,
): MetaDetails {
    if (genres.isEmpty() || moreLikeThis.isNotEmpty()) return this
    fun identity(value: String) = value.exactImdbTitle() ?: value.trim()
    val excluded = collectionItems.mapTo(mutableSetOf(identity(id))) { identity(it.id) }
    imdbId?.let { excluded.add(identity(it)) }
    verifiedImdbId?.exactImdbTitle()?.let { excluded.add(it) }

    // Count each genre once. For equal overlap prefer a more specific match,
    // preserving catalog order on ties and the winning provider's entire card.
    val wanted = genres.mapTo(mutableSetOf()) { it.trim().lowercase() }
    wanted.remove("")
    if (wanted.isEmpty()) return this
    class Match(val item: MetaPreview, val overlap: Int, val breadth: Int)
    val ranking = compareByDescending<Match> { it.overlap }.thenBy { it.breadth }
    val best = linkedMapOf<String, Match>()
    val tags = mutableSetOf<String>()
    for (item in candidates.take(1500)) {
        if (item.type != type || item.poster.isNullOrBlank() || item.name.trim().equals(name.trim(), true)) continue
        val key = identity(item.id)
        if (key.isEmpty() || key in excluded) continue
        tags.clear()
        item.genres.mapTo(tags) { it.trim().lowercase() }
        tags.remove("")
        val shared = tags.count { it in wanted }
        if (shared == 0) continue
        val match = Match(item, shared, tags.size)
        val previous = best[key]
        if (previous == null || ranking.compare(match, previous) < 0) best[key] = match
    }
    val related = best.values.sortedWith(ranking).take(12).map { it.item }
    return if (related.isEmpty()) this else copy(moreLikeThis = related, moreLikeThisSource = null, moreLikeThisHasMore = false)
}

internal fun MetaDetails.missingPictures(
    settings: TmdbSettings,
    pictures: Map<Pair<String, String>, String>,
): Map<Pair<String, String>, String> = buildMap {
    if (!settings.useArtwork) return@buildMap
    var remaining = 4300
    fun add(kind: String, name: String) {
        val key = kind to name
        val file = pictures[artworkKey(kind, name)] ?: return
        val cost = file.encodeToByteArray().size * 3 + 12
        if (size < 20 && cost <= remaining) {
            put(key, file)
            remaining -= cost
        }
    }
    if (settings.useNetworks) networks.take(6).forEach { if (it.logo.isNullOrBlank()) add("network", it.name) }
    if (settings.useProductions) productionCompanies.take(6).forEach { if (it.logo.isNullOrBlank()) add("studio", it.name) }
    if (settings.useCredits) cast.take(20).forEach { if (it.photo.isNullOrBlank()) add("cast", it.name) }
}

private val freeLicense = Regex("CC BY(-SA)? (2[.]0|2[.]5|3[.]0|4[.]0)")
private val markup = Regex("<[^>]+>")

private fun JsonObject.commonsFileTitle(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull?.takeIf { title ->
        title.startsWith("File:") && title.length in 6..512 && title.substring(5).isNotBlank() &&
            title.none { it.code in 0..31 || it.code in 127..159 }
    }

// Wikimedia Commons files have individual licenses. Omit files without verifiable reuse terms.
internal fun MetaDetails.withCommons(body: String, files: Map<Pair<String, String>, String>): MetaDetails {
    val query = (Json.parseToJsonElement(body) as? JsonObject)?.obj("query") ?: return this
    val pages = query.rows("pages")
    if (pages.size > 64) return this
    val byTitle = pages.groupBy { it.commonsFileTitle("title") }
    // The API explicitly reports canonical title normalization. Never guess a
    // case/spacing alias, chase a redirect, or choose between conflicting pages.
    val aliases = when (val normalized = query["normalized"]) {
        null -> emptyMap()
        is JsonArray -> {
            if (normalized.size > 64 || normalized.any { it !is JsonObject }) return this
            normalized.filterIsInstance<JsonObject>().groupBy { it.commonsFileTitle("from") }
        }
        else -> return this
    }
    val credits = mutableSetOf<DetailImageCredit>()
    fun picture(kind: String, name: String): String? {
        val requested = files[kind to name]?.let { "File:$it" } ?: return null
        val mappings = aliases[requested]
        val canonical = if (mappings == null) requested else
            mappings.map { it.commonsFileTitle("to") }.distinct().singleOrNull() ?: return null
        if (canonical != requested && (requested in byTitle || canonical in aliases)) return null
        val page = byTitle[canonical]?.singleOrNull() ?: return null
        val info = page.rows("imageinfo").firstOrNull() ?: return null
        val title = canonical.removePrefix("File:")
        val thumb = info.text("thumburl")?.substringBefore('?')?.takeIf {
            it.startsWith("https://thumb.wikimedia.org/wikipedia/commons/thumb/") ||
                it.startsWith("https://upload.wikimedia.org/wikipedia/commons/thumb/")
        } ?: return null
        val source = info.text("descriptionurl")?.takeIf { it.startsWith("https://commons.wikimedia.org/wiki/File:") }
            ?: return null
        val metadata = info.obj("extmetadata") ?: return null
        val license = metadata.value("LicenseShortName") ?: return null
        val artist = metadata.value("Artist")?.replace(markup, "")?.replace("&amp;", "&")?.trim().orEmpty()
        val licenseUrl = when {
            license == "Public domain" || license == "CC0" -> {
                if (metadata.value("AttributionRequired") != "false") return null
                null
            }
            freeLicense.matches(license) && artist.isNotBlank() -> metadata.value("LicenseUrl")
                ?.takeIf { it.startsWith("https://creativecommons.org/licenses/") } ?: return null
            else -> return null
        }
        credits += DetailImageCredit(title, artist, source, license, licenseUrl)
        return thumb
    }
    val updated = copy(
        cast = cast.map { person ->
            if (!person.photo.isNullOrBlank()) person else picture("cast", person.name)?.let { person.copy(photo = it) } ?: person
        },
        productionCompanies = productionCompanies.map { company ->
            if (!company.logo.isNullOrBlank()) company
            else picture("studio", company.name)?.let { company.copy(logo = it) } ?: company
        },
        networks = networks.map { company ->
            if (!company.logo.isNullOrBlank()) company
            else picture("network", company.name)?.let { company.copy(logo = it) } ?: company
        },
    )
    return if (credits.isEmpty()) this else updated.copy(imageCredits = (imageCredits + credits).distinct())
}

private val tmdbTitle = Regex("tmdb:[1-9][0-9]{0,9}")

internal fun publicTmdbProperty(type: String, id: String): String? {
    if (!tmdbTitle.matches(id)) return null
    return when (type) {
        "movie" -> "P4947"
        "series" -> "P4983"
        else -> null
    }
}

internal fun mappedImdbId(body: String): String? =
    (Json.parseToJsonElement(body) as? JsonObject)?.obj("results")?.rows("bindings")
        ?.singleOrNull()?.value("code")?.takeIf(publicId::matches)

private fun MetaDetails.needsCatalogMovieRuntime(s: TmdbSettings): Boolean =
    type == "movie" && s.useDetails && runtime.isNullOrBlank()

private fun MetaDetails.needsCatalogReleaseYear(s: TmdbSettings): Boolean =
    s.useBasicInfo && releaseInfo.isNullOrBlank()

internal fun MetaDetails.hasCatalogGaps(s: TmdbSettings): Boolean =
    s.enabled && ((s.useArtwork && (poster.isNullOrBlank() || background.isNullOrBlank() || logo.isNullOrBlank())) ||
        (s.useBasicInfo && (description.isNullOrBlank() || genres.isEmpty())) ||
        needsCatalogMovieRuntime(s) || needsCatalogReleaseYear(s))

// Only fully matched, bounded duration formats can supply absent movie runtime.
// The more permissive display formatter is deliberately not used for inference.
private val catalogMinutes = Regex("(?i)^([0-9]{1,4})\\s*(?:m|min|mins|minute|minutes)?$")
private val catalogHours = Regex("(?i)^([0-9]{1,2})\\s*h(?:ours?)?(?:\\s*([0-9]{1,2})\\s*m(?:in(?:ute)?s?)?)?$")
private val catalogClock = Regex("^([0-9]{1,2}):([0-9]{2})$")
private val catalogYear = Regex("[0-9]{4}")

private fun String.catalogRuntimeMinutes(): Int? {
    val value = trim().takeIf { it.length in 1..32 } ?: return null
    catalogMinutes.matchEntire(value)?.let {
        return it.groupValues[1].toInt().takeIf { minutes -> minutes in 1..1440 }
    }
    val match = catalogHours.matchEntire(value) ?: catalogClock.matchEntire(value) ?: return null
    val hours = match.groupValues[1].toInt()
    val minutes = match.groupValues[2].toIntOrNull() ?: 0
    return (hours * 60 + minutes).takeIf { minutes in 0..59 && it in 1..1440 }
}

private fun MetaPreview.catalogReleaseYears(): List<Int> {
    val label = releaseInfo?.trim()?.takeIf(catalogYear::matches)?.toIntOrNull()?.takeIf { it in 1000..9999 }
    val exactDay = rawReleaseDate?.trim()?.takeIf { it.length == 10 }
        ?.let { runCatching { LocalDate.parse(it).year }.getOrNull() }?.takeIf { it in 1000..9999 }
    // Both credible values participate: an internally conflicting preview must
    // not silently disappear and let another preview manufacture consensus.
    return listOfNotNull(label, exactDay)
}

// Use only the active profile's in-memory previews. Never match by translated name or year.
internal fun MetaDetails.withCatalogGaps(
    candidates: Sequence<MetaPreview>,
    requestId: String,
    s: TmdbSettings,
): MetaDetails {
    if (!hasCatalogGaps(s)) return this
    return fillPreviewGaps(matchingPreviews(candidates, requestId), s)
}

internal fun MetaDetails.matchingPreviews(candidates: Sequence<MetaPreview>, requestId: String): List<MetaPreview> {
    val code = publicTitleId(requestId) ?: return emptyList()
    return candidates.take(1500)
        .filter { it.type == type && it.id.exactImdbTitle() == code }
        .map { it.reapplyCustomPosterUrl("") }.toList()
}

internal fun MetaDetails.fillPreviewGaps(matches: List<MetaPreview>, s: TmdbSettings): MetaDetails {
    if (matches.isEmpty() || !hasCatalogGaps(s)) return this

    fun art(current: String?, select: (MetaPreview) -> String?): String? {
        if (!s.useArtwork || !current.isNullOrBlank()) return current
        return matches.firstNotNullOfOrNull { item ->
            normalizeHttpUrl(select(item))?.takeIf { it.startsWith("https://", ignoreCase = true) }
        } ?: current
    }

    return copy(
        poster = art(poster) { item -> item.poster.takeIf { item.posterShape == PosterShape.Poster } },
        background = art(background) { it.banner }?.takeIf(String::isNotBlank) ?: art(background) { it.landscapePoster },
        logo = art(logo) { it.logo },
        description = if (s.useBasicInfo && description.isNullOrBlank()) {
            matches.mapNotNull { it.description?.trim()?.takeIf { text -> text.length in 1..8192 } }
                .distinct().singleOrNull() ?: description
        } else description,
        genres = if (s.useBasicInfo && genres.isEmpty()) {
            matches.flatMap { it.genres }.map(String::trim).filter(String::isNotBlank).distinctBy { it.lowercase() }.take(20)
        } else genres,
        runtime = if (needsCatalogMovieRuntime(s)) {
            matches.mapNotNull { it.runtime?.catalogRuntimeMinutes() }.distinct().singleOrNull()?.let { "${it}m" } ?: runtime
        } else runtime,
        releaseInfo = if (needsCatalogReleaseYear(s)) {
            matches.flatMap { it.catalogReleaseYears() }.distinct().singleOrNull()?.toString() ?: releaseInfo
        } else releaseInfo,
    )
}

