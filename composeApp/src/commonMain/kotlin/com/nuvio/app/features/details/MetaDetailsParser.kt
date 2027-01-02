package com.nuvio.app.features.details

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import com.nuvio.app.features.streams.normalizeStreamType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal object MetaDetailsParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(payload: String): MetaDetails {
        val root = json.parseToJsonElement(payload).asJsonObjectOrNull()
            ?: error("Expected top-level JSON object in response")
        val meta = root.extractMetaObject()
            ?: error("Response did not contain a valid meta object")
        val links = meta.links()
        val videos = meta.videos()
        val studioRefs = meta.typedStudioRefs()

        return MetaDetails(
            id = meta.requiredString("id"),
            type = meta.requiredString("type"),
            name = meta.requiredString("name"),
            imdbId = meta.titleImdbId(),
            tvdbId = listOf("_tvdbId", "tvdb_id").firstNotNullOfOrNull { key ->
                (meta[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
            },
            poster = meta.artworkUrl("poster"),
            background = meta.artworkUrl("background") ?: meta.artworkUrl("landscapePoster"),
            logo = meta.artworkUrl("logo"),
            description = meta.string("description"),
            releaseInfo = meta.titleReleaseInfo(),
            lastAirDate = meta.string("lastAirDate"),
            status = meta.string("status"),
            imdbRating = meta.string("imdbRating") ?: meta.numericRating("imdbRating")?.toString(),
            ageRating = meta.ageRating(),
            runtime = meta.string("runtime"),
            genres = meta.stringList("genres").ifEmpty { meta.stringListOrCsv("genre") }
                .ifEmpty { meta.genreNamesFromLinks() },
            director = meta.directors(links),
            writer = meta.writers(links),
            cast = meta.cast(links),
            productionCompanies = meta.productionCompanies().withTypedStudioRefs("tmdb-company", studioRefs),
            networks = meta.companies("networks").withTypedStudioRefs("tmdb-network", studioRefs),
            country = meta.string("country")?.takeIf(String::isNotBlank)
                ?: meta.distinctNames("countries").takeIf(List<String>::isNotEmpty)?.joinToString(", "),
            awards = meta.string("awards"),
            language = meta.string("language"),
            website = meta.string("website"),
            hasScheduledVideos = meta.behaviorHints().boolean("hasScheduledVideos") == true,
            defaultVideoId = meta.behaviorHints().string("defaultVideoId"),
            trailers = meta.trailers(),
            links = links,
            seasonPosters = meta.seasonPosters(videos).ifEmpty {
                parseKeyedSeasonPosters(meta["seasonPosters"]).filterValues { url ->
                    url.startsWith("https://", ignoreCase = true) && normalizeHttpUrl(url) != null
                }
            },
            videos = videos,
            addonRatings = meta.addonCriticRatings(),
        )
    }

    private fun JsonObject.requiredString(name: String): String =
        string(name) ?: error("Missing required field '$name'")

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)
            ?.takeIf(JsonPrimitive::isString)
            ?.contentOrNull

    // AIOMetadata exposes a canonical _imdbId alias independently of the
    // addon resource ID. Preserve explicit existing IDs and accept the new
    // alias only when no nonblank explicit field or direct IMDb ID conflicts.
    private fun JsonObject.titleImdbId(): String? {
        val primary = string("imdb_id")
        if (!primary.isNullOrBlank()) return primary
        val camel = string("imdbId")
        camel?.trim()?.takeIf(IMDB_ID::matches)?.let { return it }
        if (!camel.isNullOrBlank()) return primary
        val alias = string("_imdbId")?.trim()?.takeIf(EXACT_TITLE_IMDB_ID::matches) ?: return primary
        val direct = string("id")?.trim()?.lowercase()?.removePrefix("imdb:")?.takeIf(EXACT_TITLE_IMDB_ID::matches)
        return alias.takeIf { direct == null || direct == it } ?: primary
    }

    private fun JsonObject.titleReleaseInfo(): String? {
        val primary = this["releaseInfo"] as? JsonPrimitive
        if (primary != null && primary.isString && !primary.contentOrNull.isNullOrBlank()) {
            return primary.contentOrNull
        }
        // Some authorized addon payloads supply the year as a JSON number.
        // Never synthesize a day or replace a meaningful provider range.
        if (primary != null && !primary.isString && primary != JsonNull) {
            return primary.contentOrNull?.takeIf(::isExactReleaseYear)
        }
        return (this["year"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(::isExactReleaseYear)
            ?: string("releaseInfo")
    }

    private fun isExactReleaseYear(value: String): Boolean =
        value.length == 4 && value.all { it in '0'..'9' } && value.toIntOrNull() in 1000..9999

    /** A blank preferred episode field must not mask a meaningful existing alias. */
    private fun JsonObject.episodeText(primary: String, alias: String): String? {
        val first = string(primary)
        if (!first.isNullOrBlank()) return first
        val fallback = string(alias)
        return if (!fallback.isNullOrBlank()) fallback else first ?: fallback
    }

    private fun JsonObject.artworkUrl(name: String): String? =
        string(name)?.trim()?.takeIf(String::isNotBlank)

    private fun JsonObject.array(name: String): JsonArray =
        this[name] as? JsonArray ?: JsonArray(emptyList())

    private fun JsonObject.stringList(name: String): List<String> =
        array(name).mapNotNull { element ->
            (element as? JsonPrimitive)
                ?.takeIf(JsonPrimitive::isString)
                ?.contentOrNull
                ?.takeIf(String::isNotBlank)
        }

    private fun JsonObject.stringListOrCsv(name: String): List<String> {
        val value = this[name] ?: return emptyList()
        return when (value) {
            is JsonArray -> value.mapNotNull { element ->
                (element as? JsonPrimitive)
                    ?.takeIf(JsonPrimitive::isString)
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
            }
            is JsonPrimitive -> value
                .takeIf(JsonPrimitive::isString)
                ?.contentOrNull
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotBlank)
                .orEmpty()
            else -> emptyList()
        }
    }

    private fun JsonObject.numericRating(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.contentOrNull
            ?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 }

    private fun JsonObject.imageAlias(key: String): String? =
        normalizeHttpUrl(string(key))?.takeIf { it.startsWith("https://", ignoreCase = true) }

    private fun JsonObject.companies(vararg keys: String): List<MetaCompany> {
        class Observation(val name: String, val index: Long, val tmdbId: Int?) {
            var logo: String? = null
            var logoIndex: Long = Long.MAX_VALUE
            fun company() = MetaCompany(name = name, logo = logo, tmdbId = tmdbId)
        }
        class Label {
            var untyped: Observation? = null
            var firstExplicit: Observation? = null
            // Extra map only when this label has competing positive IDs.
            var namesakes: MutableMap<Int, Observation>? = null
        }
        val labels = linkedMapOf<String, Label>()
        var index = 0L
        var hasNamesakes = false
        for (source in listOfNotNull(this, objectValue("app_extras"))) {
            for (key in keys) {
                for (entry in source.array(key)) {
                    val obj = entry as? JsonObject
                    val name = (obj?.string("name") ?: (entry as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull)
                        ?.trim()?.takeIf(String::isNotBlank) ?: continue
                    val position = index++
                    val label = labels.getOrPut(name.lowercase()) { Label() }
                    // Generic addon IDs are not necessarily TMDB entity IDs.
                    val tmdbId = obj?.creditTmdbId()
                    val first = label.firstExplicit
                    val observation = when {
                        tmdbId == null -> {
                            // Untyped rows cannot supply either namesake; a later logo
                            // also cannot beat an already observed explicit logo.
                            if (label.namesakes != null || first?.logo != null) continue
                            label.untyped ?: Observation(name, position, null).also { label.untyped = it }
                        }
                        first == null -> Observation(name, position, tmdbId).also { label.firstExplicit = it }
                        first.tmdbId == tmdbId -> first
                        else -> {
                            val namesakes = label.namesakes ?: linkedMapOf<Int, Observation>().also {
                                label.namesakes = it
                                // A new explicit ID makes all untyped observations ambiguous.
                                label.untyped = null
                                hasNamesakes = true
                            }
                            namesakes.getOrPut(tmdbId) { Observation(name, position, tmdbId) }
                        }
                    }
                    if (observation.logo == null) {
                        val logo = obj?.imageAlias("logo") ?: obj?.imageAlias("logoUrl")
                        if (logo != null) {
                            observation.logo = logo
                            observation.logoIndex = position
                        }
                    }
                }
            }
        }
        val ordered = mutableListOf<Pair<Long, MetaCompany>>()
        for (label in labels.values) {
            val first = label.firstExplicit
            val untyped = label.untyped
            val namesakes = label.namesakes
            if (namesakes != null) {
                checkNotNull(first).let { ordered += it.index to it.company() }
                for (other in namesakes.values) ordered += other.index to other.company()
            } else {
                val earliest = if (first == null || untyped != null && untyped.index < first.index)
                    checkNotNull(untyped) else first
                val logo = if (first == null || untyped != null && untyped.logoIndex < first.logoIndex)
                    untyped?.logo else first.logo
                ordered += earliest.index to MetaCompany(name = earliest.name, logo = logo, tmdbId = first?.tmdbId)
            }
        }
        // Without namesakes insertion order already equals the earliest admitted row.
        // On conflict, restore global order using only the retained identities.
        if (hasNamesakes) ordered.sortBy { it.first }
        return ordered.map { it.second }
    }

    /** A documented name-only addon alias; opaque provider identifiers are never inferred as TMDB IDs. */
    private fun JsonObject.productionCompanies(): List<MetaCompany> {
        val explicit = companies("productionCompanies", "production_companies")
        val names = explicit.mapTo(mutableSetOf()) { it.name.lowercase() }
        val fallback = distinctNames("studios").filter { names.add(it.lowercase()) }.map { MetaCompany(name = it) }
        return explicit + fallback
    }

    // AIOMetadata explicitly distinguishes TMDB company and network refs.
    // These are person-independent, typed entity identifiers, not generic
    // addon IDs. Never infer identity from an unlisted ref or another source.
    private fun JsonObject.typedStudioRefs(): Map<Pair<String, String>, Int> {
        val rows = this["_studioRefs"] as? JsonArray ?: return emptyMap()
        if (rows.size > 128) return emptyMap()
        return rows.filterIsInstance<JsonObject>().mapNotNull { row ->
            val source = row.string("source")?.takeIf { it == "tmdb-company" || it == "tmdb-network" }
                ?: return@mapNotNull null
            val name = row.string("name")?.trim()?.takeIf(String::isNotBlank)?.lowercase()
                ?: return@mapNotNull null
            val id = (row["id"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it > 0 }
            (source to name) to id
        }.groupBy({ it.first }, { it.second }).mapNotNull { (key, ids) ->
            // Invalid or competing observations do not silently disappear.
            ids.distinct().singleOrNull()?.let { key to it }
        }.toMap()
    }

    private fun List<MetaCompany>.withTypedStudioRefs(
        source: String,
        refs: Map<Pair<String, String>, Int>,
    ): List<MetaCompany> {
        if (refs.isEmpty()) return this
        return map { company ->
            if (company.tmdbId != null) company
            else refs[source to company.name.trim().lowercase()]?.let { company.copy(tmdbId = it) } ?: company
        }
    }

    private fun JsonObject.distinctNames(key: String): List<String> =
        stringList(key).map(String::trim).filter(String::isNotBlank).distinctBy(String::lowercase)

    private fun JsonObject.links(): List<MetaLink> =
        array("links").mapNotNull { element ->
            val link = element as? JsonObject ?: return@mapNotNull null
            val linkName = link.string("name") ?: return@mapNotNull null
            val category = link.string("category") ?: return@mapNotNull null
            val url = link.string("url") ?: return@mapNotNull null
            MetaLink(name = linkName, category = category, url = url)
        }

    private fun JsonObject.int(name: String): Int? =
        (this[name] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.boolean(name: String): Boolean? =
        (this[name] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.behaviorHints(): JsonObject =
        this["behaviorHints"] as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.extractMetaObject(): JsonObject? {
        val data = this["data"].asJsonObjectOrNull()
        val candidates = listOfNotNull(
            this["meta"].asJsonObjectOrNull(),
            data?.get("meta").asJsonObjectOrNull(),
            data?.takeIf { it.looksLikeMetaObject() },
            this.takeIf { it.looksLikeMetaObject() },
        )
        return candidates.firstOrNull()
    }

    private fun JsonObject.looksLikeMetaObject(): Boolean =
        string("id") != null && string("type") != null && string("name") != null

    private fun JsonObject.ageRating(): String? {
        val appExtras = this["app_extras"] as? JsonObject
        return listOf(
            string("ageRating"),
            appExtras?.string("certificationLocal"),
            appExtras?.string("certification"),
        ).firstNotNullOfOrNull { value ->
            value?.trim()?.takeIf(String::isNotBlank)
        }
    }

    private fun JsonObject.creditTmdbId(): Int? =
        int("tmdbId")?.takeIf { it > 0 } ?: int("tmdb_id")?.takeIf { it > 0 }

    // Department names are too broad: an assistant director is not a director credit.
    private fun JsonObject.crewNames(vararg jobs: String): List<String> =
        objectValue("credits")?.array("crew")?.mapNotNull { item ->
            val crew = item as? JsonObject ?: return@mapNotNull null
            val job = crew.string("job")?.trim() ?: return@mapNotNull null
            crew.string("name")?.takeIf { jobs.any { it.equals(job, ignoreCase = true) } }
        }.orEmpty()

    private fun JsonObject.directors(links: List<MetaLink>): List<String> {
        val appExtras = this["app_extras"] as? JsonObject
        val topLevel = personNameList("director") + personNameList("directors")
        val extraDirectors = appExtras.personNameList("directors")
        val linkDirectors = links.filter { link ->
            link.category.equals("director", ignoreCase = true) ||
                link.category.equals("directors", ignoreCase = true)
        }.map(MetaLink::name)

        return (topLevel + extraDirectors + linkDirectors + crewNames("Director"))
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    }

    private fun JsonObject.cast(links: List<MetaLink>): List<MetaPerson> {
        val appExtras = this["app_extras"] as? JsonObject
        val appExtraCast = appExtras.people("cast")
        val topLevelCast = people("cast")
        val linkedCast = links.filter { link ->
            link.category.equals("cast", ignoreCase = true) ||
                link.category.equals("actor", ignoreCase = true) ||
                link.category.equals("actors", ignoreCase = true)
        }.map { link ->
            MetaPerson(name = link.name)
        }

        return mergePeople(appExtraCast, topLevelCast, linkedCast, objectValue("credits").people("cast"))
    }

    private fun JsonObject.writers(links: List<MetaLink>): List<String> {
        val appExtras = this["app_extras"] as? JsonObject
        val topLevel = personNameList("writer") + personNameList("writers")
        val extraWriters = appExtras.personNameList("writers")
        val linkWriters = links.filter { link ->
            link.category.equals("writer", ignoreCase = true) ||
                link.category.equals("writers", ignoreCase = true) ||
                link.category.equals("screenplay", ignoreCase = true)
        }.map(MetaLink::name)

        return (topLevel + extraWriters + linkWriters + crewNames("Writer", "Screenplay"))
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    }

    private fun JsonObject?.personNameList(name: String): List<String> =
        people(name).map(MetaPerson::name)

    private fun JsonObject?.people(name: String): List<MetaPerson> {
        if (this == null) return emptyList()
        return when (val value = this[name]) {
            is JsonArray -> value.mapNotNull { element ->
                when (element) {
                    is JsonObject -> {
                        val personName = element.string("name")?.trim()
                            ?.takeIf(String::isNotBlank)
                            ?: return@mapNotNull null
                        MetaPerson(
                            name = personName,
                            role = element.string("character")?.trim()?.takeIf(String::isNotBlank)
                                ?: element.string("role")?.trim()?.takeIf(String::isNotBlank),
                            photo = element.string("photo")?.trim()?.takeIf(String::isNotBlank)
                                ?: element.imageAlias("image"),
                            tmdbId = element.creditTmdbId(),
                        )
                    }
                    is JsonPrimitive -> element
                        .takeIf(JsonPrimitive::isString)
                        ?.contentOrNull
                        ?.trim()
                        ?.takeIf(String::isNotBlank)
                        ?.let(::MetaPerson)
                    else -> null
                }
            }
            is JsonPrimitive -> value
                .takeIf(JsonPrimitive::isString)
                ?.contentOrNull
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotBlank)
                ?.map(::MetaPerson)
                .orEmpty()
            else -> emptyList()
        }
    }

    private fun mergePeople(vararg groups: List<MetaPerson>): List<MetaPerson> {
        val merged = linkedMapOf<String, MetaPerson>()
        groups.forEach { group ->
            group.forEach { person ->
                val normalizedName = person.name.trim()
                if (normalizedName.isBlank()) return@forEach
                val key = normalizedName.lowercase()
                val existing = merged[key]
                merged[key] = if (existing == null) {
                    person.copy(name = normalizedName)
                } else {
                    existing.copy(
                        role = existing.role ?: person.role,
                        photo = existing.photo ?: person.photo,
                        tmdbId = existing.tmdbId ?: person.tmdbId,
                    )
                }
            }
        }
        return merged.values.toList()
    }

    private fun JsonObject.videos(): List<MetaVideo> =
        array("videos").mapNotNull { element ->
            val video = element as? JsonObject ?: return@mapNotNull null
            val id = video.string("id") ?: return@mapNotNull null
            val title = video.episodeText("title", "name") ?: return@mapNotNull null
            MetaVideo(
                id = id,
                title = title,
                released = video.episodeText("released", "firstAired"),
                available = video.boolean("available") ?: true,
                thumbnail = video.string("thumbnail"),
                seasonPoster = video.episodeText("seasonPoster", "season_poster_path"),
                season = video.int("season"),
                episode = video.int("episode") ?: video.wholeNumber("number").takeIf { video.int("season") != null },
                overview = video.episodeText("overview", "description"),
                runtime = parseRuntimeMinutes((video["runtime"] as? JsonPrimitive)?.contentOrNull),
                rating = video.string("rating")?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 }
                    ?: video.numericRating("rating"),
                streams = video.embeddedStreams(),
                imdbId = ((video["imdb_id"] ?: video["imdbId"]) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    ?.takeIf { IMDB_ID.matches(it) },
                imdbSeason = video.wholeNumber("imdbSeason") ?: video.wholeNumber("imdb_season"),
                imdbEpisode = video.wholeNumber("imdbEpisode") ?: video.wholeNumber("imdb_episode"),
            )
        }

    private val IMDB_ID = Regex("tt\\d+")
    private val EXACT_TITLE_IMDB_ID = Regex("tt[0-9]{7,10}")

    /** A whole number sent as a number or as text; null for anything else. */
    private fun JsonObject.wholeNumber(name: String): Int? {
        val value = this[name] as? JsonPrimitive ?: return null
        val text = value.contentOrNull?.trim() ?: return null
        if (value.isString) return text.toIntOrNull()?.takeIf { it >= 0 }
        return text.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && it >= 0.0 && it <= Int.MAX_VALUE }?.toInt()
    }

    private fun JsonObject.seasonPosters(videos: List<MetaVideo>): Map<Int, String> {
        val appExtras = this["app_extras"] as? JsonObject ?: return emptyMap()
        val keyed = parseKeyedSeasonPosters(appExtras["seasonPosters"])
            .ifEmpty { parseKeyedSeasonPosters(appExtras["seasonPosterByNumber"]) }
        if (keyed.isNotEmpty()) return keyed

        val posters = appExtras["seasonPosters"] as? JsonArray ?: return emptyMap()
        val seasons = videos
            .mapNotNull(MetaVideo::season)
            .filter { it >= SPECIALS_SEASON_NUMBER }
            .distinct()
            .sorted()
        val positiveSeasons = seasons.filter { it > SPECIALS_SEASON_NUMBER }
        val posterSeasons = when {
            seasons.size == posters.size -> seasons
            positiveSeasons.size == posters.size -> positiveSeasons
            positiveSeasons.isNotEmpty() &&
                posters.size == positiveSeasons.size + 1 &&
                posters.firstOrNull() == JsonNull -> listOf(SPECIALS_SEASON_NUMBER) + positiveSeasons
            else -> List(posters.size) { index -> index + 1 }
        }
        return posters.mapIndexedNotNull { index, element ->
            (element as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotBlank)
                ?.let { posterSeasons[index] to it }
        }.toMap()
    }

    private fun parseKeyedSeasonPosters(element: JsonElement?): Map<Int, String> {
        val posters = element as? JsonObject ?: return emptyMap()
        return posters.entries.mapNotNull { (key, value) ->
            val season = key.toIntOrNull() ?: return@mapNotNull null
            (value as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotBlank)
                ?.let { season to it }
        }.toMap()
    }

    private fun JsonObject.trailers(): List<MetaTrailer> {
        val trailerStreams = array("trailerStreams")
        val streamNamesByYouTubeKey = mutableMapOf<String, String>()
        val streamDescriptionsByYouTubeKey = mutableMapOf<String, TrailerDescriptionCandidates>()
        for (element in trailerStreams) {
            val stream = element as? JsonObject ?: continue
            val ytId = stream.string("ytId")?.trim()?.takeIf { it.isNotBlank() } ?: continue
            if (ytId !in streamNamesByYouTubeKey) {
                val name = listOf("title", "name", "description").firstNotNullOfOrNull { field ->
                    stream.string(field)?.trim()?.takeIf { it.isNotBlank() }
                }
                if (name != null) streamNamesByYouTubeKey[ytId] = name
            }
            val description = stream.string("description")
            if (!description.isNullOrBlank()) {
                streamDescriptionsByYouTubeKey.getOrPut(ytId) { TrailerDescriptionCandidates() }.add(description)
            }
        }

        val legacy = legacyTrailers(streamNamesByYouTubeKey, streamDescriptionsByYouTubeKey)
        val seenYouTubeKeys = legacy.filter { it.url == null }.mapTo(mutableSetOf()) { it.key }
        val seenUrls = legacy.mapNotNullTo(mutableSetOf()) { it.url }

        val fromStreams = trailerStreams.mapNotNull { element ->
            val stream = element as? JsonObject ?: return@mapNotNull null
            val name = listOf("title", "name", "description").firstNotNullOfOrNull { field ->
                stream.string(field)?.trim()?.takeIf { it.isNotBlank() }
            }
            val thumbnail = normalizeHttpUrl(stream.string("thumbnail"))
            val description = boundedTrailerDescription(stream.string("description"), name)
            val ytId = stream.string("ytId")?.trim()?.takeIf { it.isNotBlank() }
            if (ytId != null) {
                if (!seenYouTubeKeys.add(ytId)) return@mapNotNull null
                val resolvedName = name ?: runBlocking { getString(Res.string.generic_trailer) }
                return@mapNotNull MetaTrailer(
                    id = ytId, key = ytId,
                    name = resolvedName,
                    site = "YouTube", thumbnail = thumbnail,
                    description = description ?: streamDescriptionsByYouTubeKey[ytId]?.firstForTitle(resolvedName),
                )
            }
            val url = normalizeDirectTrailerUrl(stream.string("url")) ?: return@mapNotNull null
            if (!seenUrls.add(url)) return@mapNotNull null
            MetaTrailer(
                id = url, key = url,
                name = name ?: runBlocking { getString(Res.string.generic_trailer) },
                site = "Direct", url = url, thumbnail = thumbnail,
                description = description,
            )
        }
        return (legacy + fromStreams).sortedByDescending { it.directUrlOrNull() != null }
    }

    private fun JsonObject.legacyTrailers(
        streamNamesByYouTubeKey: Map<String, String>,
        streamDescriptionsByYouTubeKey: Map<String, TrailerDescriptionCandidates>,
    ): List<MetaTrailer> =
        array("trailers").mapNotNull { element ->
            val trailer = element as? JsonObject ?: return@mapNotNull null
            val key = trailer.string("key") ?: trailer.string("source") ?: trailer.string("ytId")
                ?: trailer.string("ytid") ?: return@mapNotNull trailer.directUrlTrailer()
            val normalizedKey = key.trim()
            if (normalizedKey.isEmpty()) return@mapNotNull null
            val name = trailer.string("name")?.takeIf { it.isNotBlank() }
                ?: streamNamesByYouTubeKey[normalizedKey]
                ?: runBlocking { getString(Res.string.generic_trailer) }
            val displayName = trailer.string("displayName")?.takeIf { it.isNotBlank() }
            val displayTitle = displayName ?: name
            val description = boundedTrailerDescription(trailer.string("description"), displayTitle)
                ?: streamDescriptionsByYouTubeKey[normalizedKey]?.firstForTitle(displayTitle)
            MetaTrailer(
                id = trailer.string("id")?.takeIf { it.isNotBlank() } ?: normalizedKey,
                key = normalizedKey,
                name = name,
                site = trailer.string("site")?.takeIf { it.isNotBlank() } ?: "YouTube",
                size = trailer.int("size"),
                type = trailer.string("type")?.takeIf { it.isNotBlank() }
                    ?: runBlocking { getString(Res.string.generic_trailer) },
                official = trailer.boolean("official") == true,
                publishedAt = trailer.string("published_at") ?: trailer.string("publishedAt"),
                seasonNumber = trailer.int("seasonNumber") ?: trailer.int("season_number"),
                displayName = displayName,
                description = description,
            )
        }

    private fun JsonObject.directUrlTrailer(): MetaTrailer? {
        val url = normalizeDirectTrailerUrl(string("url")) ?: return null
        val name = listOf("title", "name", "description").firstNotNullOfOrNull { field ->
            string(field)?.trim()?.takeIf { it.isNotBlank() }
        }
        return MetaTrailer(
            id = url, key = url,
            name = name ?: runBlocking { getString(Res.string.generic_trailer) },
            site = "Direct",
            type = string("type")?.takeIf { it.isNotBlank() } ?: "Trailer",
            url = url, thumbnail = normalizeHttpUrl(string("thumbnail")),
            description = boundedTrailerDescription(string("description"), name),
        )
    }

    private fun JsonObject.embeddedStreams(): List<StreamItem> {
        val arr = this["streams"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj.string("url")
            val infoHash = obj.string("infoHash")
            val externalUrl = obj.string("externalUrl")
            if (url == null && infoHash == null && externalUrl == null) return@mapNotNull null

            val hintsObj = obj["behaviorHints"] as? JsonObject
            val proxyHeaders = hintsObj
                ?.objectValue("proxyHeaders")
                ?.toProxyHeaders()
            val streamData = obj["streamData"] as? JsonObject
            val addonName = streamData?.string("addon")
                ?: obj.string("name")
                ?: runBlocking { getString(Res.string.source_embedded) }
            StreamItem(
                name = obj.string("name"),
                description = obj.string("description") ?: obj.string("title"),
                url = url,
                infoHash = infoHash,
                fileIdx = obj.int("fileIdx"),
                externalUrl = externalUrl,
                addonName = addonName,
                addonId = "embedded",
                streamType = normalizeStreamType(obj.string("type")),
                behaviorHints = StreamBehaviorHints(
                    bingeGroup = hintsObj?.string("bingeGroup"),
                    notWebReady = (hintsObj?.boolean("notWebReady") ?: false) || proxyHeaders != null,
                    videoSize = hintsObj?.long("videoSize"),
                    filename = hintsObj?.string("filename"),
                    proxyHeaders = proxyHeaders,
                ),
            )
        }
    }

    private fun JsonObject.objectValue(name: String): JsonObject? =
        this[name] as? JsonObject

    private fun JsonObject.stringMap(): Map<String, String> =
        entries.mapNotNull { (key, value) ->
            (value as? JsonPrimitive)
                ?.takeIf(JsonPrimitive::isString)
                ?.contentOrNull
                ?.takeIf(String::isNotBlank)
                ?.let { key to it }
        }.toMap()

    private fun JsonObject.toProxyHeaders(): StreamProxyHeaders? {
        val requestHeaders = objectValue("request")?.stringMap().orEmpty().takeIf { it.isNotEmpty() }
        val responseHeaders = objectValue("response")?.stringMap().orEmpty().takeIf { it.isNotEmpty() }
        if (requestHeaders == null && responseHeaders == null) {
            return null
        }
        return StreamProxyHeaders(
            request = requestHeaders,
            response = responseHeaders,
        )
    }

    private fun JsonObject.long(name: String): Long? =
        (this[name] as? JsonPrimitive)?.longOrNull
}

private fun JsonElement?.asJsonObjectOrNull(): JsonObject? = this as? JsonObject

