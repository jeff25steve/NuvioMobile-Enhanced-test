package com.nuvio.app.features.details

import com.nuvio.app.core.poster.reapplyCustomPosterUrl
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityHeader
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbEntityRailType
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

// Only IDs cross the provider boundary. Names, role, artwork and the originating
// title are local presentation data and never become search terms.
@Serializable
data class CreditSource(
    val wikiId: String? = null,
    val mazeId: Int? = null,
    val artwork: String? = null,
    val role: String? = null,
    val titleId: String? = null,
    val titleType: String? = null,
    val titleName: String? = null,
    val titlePoster: String? = null,
    /** Verified public lookup alias; never replaces the original addon card's route ID. */
    val verifiedOriginImdbId: String? = null,
)

internal fun MetaDetails?.creditSource(wiki: String?, maze: Int?, image: String?, role: String? = null) =
    CreditSource(
        wikiId = wiki, mazeId = maze, artwork = image, role = role,
        titleId = this?.id, titleType = this?.type, titleName = this?.name, titlePoster = this?.poster,
        verifiedOriginImdbId = this?.let { it.publicTitleId(it.id) },
    )

internal enum class CreditKind(val relation: String) {
    PERSON("(wdt:P161|wdt:P57|wdt:P58)"), COMPANY("wdt:P272"), NETWORK("wdt:P449")
}

internal data class PublicCredits(
    val titles: List<MetaPreview> = emptyList(),
    val description: String? = null,
    val born: String? = null,
    val died: String? = null,
    val place: String? = null,
    val mazePersonId: Int? = null,
    val wikiPage: PublicCreditPageInfo? = null,
)

internal enum class MazeCreditKind(val path: String) {
    CAST("castcredits"), CREW("crewcredits"),
}

/** These are independent, bounded public sources; one partial list must not suppress another. */
internal suspend fun collectPublicCredits(
    personId: Int?,
    fromWiki: suspend () -> PublicCredits,
    fromMaze: suspend (Int, MazeCreditKind) -> List<MetaPreview>,
): PublicCredits = coroutineScope {
    val wiki = async { fromWiki() }
    val person = personId?.takeIf { it > 0 }
    val cast = person?.let { async { fromMaze(it, MazeCreditKind.CAST) } }
    val crew = person?.let { async { fromMaze(it, MazeCreditKind.CREW) } }
    val base = wiki.await()
    if (person == null) base else base.withMazeCredits(person, cast?.await().orEmpty() + crew?.await().orEmpty())
}

/** Only supplement exact, typed IMDb works; keep Wiki's known values and localized title. */
private fun PublicCredits.withMazeCredits(personId: Int, shows: List<MetaPreview>): PublicCredits {
    if (shows.isEmpty()) return this
    val merged = titles.toMutableList()
    val positions = titles.mapIndexed { index, item -> item.id to index }.toMap().toMutableMap()
    var contributed = false
    for (show in shows) {
        if (show.type != "series" || !imdb.matches(show.id)) continue
        val index = positions[show.id]
        if (index == null) {
            positions[show.id] = merged.size
            merged.add(show)
            contributed = true
            continue
        }
        val existing = merged[index]
        if (existing.type != "series" || existing.rawReleaseDate != null) continue
        val date = show.rawReleaseDate?.takeIf {
            existing.releaseInfo == null || existing.releaseInfo == it.take(4)
        } ?: continue
        merged[index] = existing.copy(rawReleaseDate = date, releaseInfo = existing.releaseInfo ?: date.take(4))
        contributed = true
    }
    return if (contributed) copy(titles = merged, mazePersonId = personId) else this
}

private val qid = Regex("Q[1-9][0-9]{0,11}")
private val imdb = Regex("tt[0-9]{7,10}")
private fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
    ?.trim()?.takeIf { it.isNotEmpty() && it.length <= 512 }
private fun JsonObject.binding(key: String) = (get(key) as? JsonObject)?.field("value")
private fun JsonObject.label(key: String) = binding(key)?.takeUnless(qid::matches)
private fun JsonObject.entity(key: String) = binding(key)?.removePrefix("http://www.wikidata.org/entity/")
    ?.removePrefix("https://www.wikidata.org/entity/")?.takeIf(qid::matches)

internal fun List<JsonObject>.creditIdentities(kind: String): Map<String, String> =
    filter { it.binding("kind") == kind }.groupBy { it.label("entityLabel")?.lowercase() }
        .mapNotNull { (name, rows) ->
            val id = rows.map { it.entity("entity") }.distinct().singleOrNull()
            if (name != null && id != null) name to id else null
        }.toMap()

internal fun creditQuery(
    id: String,
    kind: CreditKind,
    language: String,
    missingMedia: PublicCreditMedia? = null,
    page: PublicCreditPageRequest? = null,
): String? {
    if (!qid.matches(id) || page?.isValid() == false ||
        (page?.media != null && missingMedia != null && page.media != missingMedia)
    ) return null
    val requestedMedia = page?.media ?: missingMedia
    val typedFilter = requestedMedia?.let { """FILTER(?type = "${it.type}")""" }.orEmpty()
    val sortExpression = """IF(STRENDS(COALESCE(?releaseKey, ""), "-99-99"), SUBSTR(?releaseKey, 1, 4), COALESCE(?releaseKey, ""))"""
    val pageFilter = page?.let { request ->
        val after = request.after
        val boundary = if (after == null) "" else """
            FILTER(?pageSort < "${after.releaseSortKey}" ||
                   (?pageSort = "${after.releaseSortKey}" && STR(?work) > "http://www.wikidata.org/entity/${after.workQid}"))
        """.trimIndent()
        "BIND($sortExpression AS ?pageSort)\n$boundary"
    }.orEmpty()
    val orderBy = if (page == null) "DESC($sortExpression) ?work" else "DESC(?pageSort) STR(?work)"
    val limit = page?.let { it.size + 1 } ?: 300
    val entityClassFamilies = page != null && kind != CreditKind.PERSON
    val classes = if (entityClassFamilies) """(wd:Q11424 "movie") (wd:Q506240 "movie") (wd:Q5398426 "series") (wd:Q1259759 "series") (wd:Q526877 "series")"""
        else """(wd:Q11424 "movie") (wd:Q5398426 "series") (wd:Q1259759 "series")"""
    val classPath = if (entityClassFamilies) "wdt:P31/wdt:P279*" else "wdt:P31"
    val excludeParts = if (entityClassFamilies) """
        FILTER NOT EXISTS {
          VALUES ?partClass { wd:Q21191270 wd:Q3464665 wd:Q61704031 wd:Q24856 }
          ?work wdt:P31/wdt:P279* ?partClass.
        }
    """.trimIndent() else ""
    val lang = language.substringBefore('-').lowercase().takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
    // A person's independent date/place facts must not multiply every credited title.
    // Each header subquery contributes at most one uniquely supported value.
    val facts = if (kind == CreditKind.PERSON) """
        OPTIONAL {
          SELECT ?subject (SAMPLE(?bornValue) AS ?born) WHERE {
            VALUES ?subject { wd:$id }
            ?subject p:P569/psv:P569 ?b. ?b wikibase:timePrecision 11; wikibase:timeValue ?bornValue.
          } GROUP BY ?subject HAVING (COUNT(DISTINCT ?bornValue) = 1)
        }
        OPTIONAL {
          SELECT ?subject (SAMPLE(?diedValue) AS ?died) WHERE {
            VALUES ?subject { wd:$id }
            ?subject p:P570/psv:P570 ?d. ?d wikibase:timePrecision 11; wikibase:timeValue ?diedValue.
          } GROUP BY ?subject HAVING (COUNT(DISTINCT ?diedValue) = 1)
        }
        OPTIONAL {
          SELECT ?subject (SAMPLE(?placeValue) AS ?place) WHERE {
            VALUES ?subject { wd:$id }
            ?subject wdt:P19 ?placeValue.
          } GROUP BY ?subject HAVING (COUNT(DISTINCT ?placeValue) = 1)
        }
    """ else """
        OPTIONAL {
          SELECT ?subject (SAMPLE(?placeValue) AS ?place) WHERE {
            VALUES ?subject { wd:$id }
            ?subject wdt:P17 ?placeValue.
          } GROUP BY ?subject HAVING (COUNT(DISTINCT ?placeValue) = 1)
        }
    """
    // Group release observations before the title limit. A year/month-only
    // date sorts after a precise day in the same year, but remains year-only
    // when decoded; never expose Wikibase's padded month/day as a premiere.
    return """
        SELECT DISTINCT ?subject ?subjectDescription ?born ?died ?placeLabel ?work ?workLabel ?type ?code ?releaseKey WHERE {
          {
            VALUES ?subject { wd:$id }
            $facts
          }
          UNION {
            SELECT ?subject ?work ?type ?code ?releaseKey WHERE {
              {
                SELECT ?subject ?work (SAMPLE(?candidateType) AS ?type) (SAMPLE(?candidateCode) AS ?code)
                       (MIN(?releaseSortKey) AS ?releaseKey) WHERE {
                  VALUES ?subject { wd:$id }
                  VALUES (?class ?candidateType) { $classes }
                  ?work ${kind.relation} ?subject; $classPath ?class; wdt:P345 ?candidateCode.
                  $excludeParts
                  OPTIONAL {
                    ?work p:P577 ?statement. ?statement a wikibase:BestRank; psv:P577 ?date.
                    ?date wikibase:timeValue ?release; wikibase:timePrecision ?precision.
                    FILTER(?precision IN (9,10,11) && YEAR(?release) >= 1000 && YEAR(?release) <= 9999)
                    FILTER(?precision = 9 || (MONTH(?release) >= 1 && MONTH(?release) <= 12))
                    BIND(IF(?precision = 11, SUBSTR(STR(?release), 1, 10),
                         CONCAT(STR(YEAR(?release)), "-99-99")) AS ?releaseSortKey)
                  }
                } GROUP BY ?subject ?work
                  HAVING (COUNT(DISTINCT ?candidateCode) = 1 && COUNT(DISTINCT ?candidateType) = 1)
              }
              FILTER(REGEX(STR(?code), "^tt[0-9]{7,10}$"))
              # Do not let the title cap hide a conflicting public identity.
              FILTER NOT EXISTS { ?otherWork wdt:P345 ?code. FILTER(?otherWork != ?work) }
              $typedFilter
              $pageFilter
            } ORDER BY $orderBy
              LIMIT $limit
          }
          SERVICE wikibase:label { bd:serviceParam wikibase:language "$lang,en,mul". }
        }
    """.trimIndent()
}

private fun String.day() = take(10).takeIf { runCatching { kotlinx.datetime.LocalDate.parse(it) }.isSuccess }
private fun title(code: String, type: String, name: String, year: String?, date: String?) =
    MetaPreview(code, type, name, poster = "https://images.metahub.space/poster/medium/$code/img",
        releaseInfo = year, rawReleaseDate = date)

internal data class PublicRelease(val year: String, val day: String?)

// A year-precision Wikibase timestamp can look like January 1. Never turn
// its padded month or day into an actual premiere date.
internal fun List<JsonObject>.firstPublicRelease(): PublicRelease? {
    val dates = mapNotNull { item ->
        val raw = item.binding("release") ?: return@mapNotNull null
        val precision = item.binding("precision") ?: if (raw.length == 10) "11" else return@mapNotNull null
        val year = raw.take(4).takeIf { it.toIntOrNull() in 1000..9999 } ?: return@mapNotNull null
        when (precision) {
            "9" -> PublicRelease(year, null)
            "10" -> if (raw.substringAfter('-', "").take(2).toIntOrNull() in 1..12) PublicRelease(year, null) else null
            "11" -> raw.day()?.let { PublicRelease(year, it) }
            else -> null
        }
    }
    return dates.minWithOrNull(compareBy<PublicRelease> { it.year }.thenBy { it.day == null }.thenBy { it.day })
}

/** Grouped credit response dates use a reversible ordering key, not a padded display date. */
private fun List<JsonObject>.creditPublicRelease(): PublicRelease? {
    val keys = mapNotNull { it.binding("releaseKey") }
    if (keys.isEmpty()) return firstPublicRelease()
    val key = keys.distinct().singleOrNull()?.takeIf { it.length == 10 } ?: return null
    val year = key.take(4).takeIf { it.toIntOrNull() in 1000..9999 } ?: return null
    if (key == "$year-99-99") return PublicRelease(year, null)
    val day = key.day()?.takeIf { it == key } ?: return null
    return PublicRelease(year, day)
}

internal fun parseCredits(body: String, id: String): PublicCredits {
    val rows = Json.parseToJsonElement(body).jsonObject["results"]?.jsonObject?.get("bindings")
        ?.jsonArray.orEmpty().filterIsInstance<JsonObject>().filter { it.entity("subject") == id }
    fun unique(key: String) = rows.mapNotNull { it.label(key) }.distinct().singleOrNull()
    val ambiguous = rows.groupBy { it.entity("work") }.filterValues { records ->
        records.mapNotNull { it.binding("code") }.distinct().size > 1
    }.keys
    val titles = rows.groupBy { it.binding("code") }.mapNotNull { (code, group) ->
        if (code == null || !imdb.matches(code)) return@mapNotNull null
        val row = group.first()
        val work = row.entity("work") ?: return@mapNotNull null
        if (work in ambiguous) return@mapNotNull null
        if (group.any { it.entity("work") != work || it.binding("type") != row.binding("type") }) return@mapNotNull null
        val type = row.binding("type")?.takeIf { it == "movie" || it == "series" } ?: return@mapNotNull null
        val name = row.label("workLabel") ?: return@mapNotNull null
        val release = group.creditPublicRelease()
        title(code, type, name, release?.year, release?.day)
    }.sortedByDescending { it.rawReleaseDate ?: it.releaseInfo }
    return PublicCredits(titles, unique("subjectDescription"), unique("born")?.day(), unique("died")?.day(), unique("placeLabel"))
}

internal fun mazeCredits(body: String, id: Int): List<MetaPreview> =
    Json.parseToJsonElement(body).jsonArray.filterIsInstance<JsonObject>().mapNotNull { row ->
        val person = row["_links"]?.jsonObject?.get("person")?.jsonObject?.field("href")
        if (person != null && person != "https://api.tvmaze.com/people/$id") return@mapNotNull null
        val show = row["_embedded"]?.jsonObject?.get("show") as? JsonObject ?: return@mapNotNull null
        val code = (show["externals"] as? JsonObject)?.field("imdb")?.takeIf(imdb::matches) ?: return@mapNotNull null
        val date = show.field("premiered")?.day()
        title(code, "series", show.field("name") ?: return@mapNotNull null, date?.take(4), date)
    }.distinctBy { it.id }

// Only decorate confirmed works. Matching title text alone is never sufficient.
internal fun PublicCredits.withCatalog(candidates: Sequence<MetaPreview>): PublicCredits {
    if (titles.isEmpty()) return this
    val known = titles.associateBy { it.id }
    val matches = mutableMapOf<String, MetaPreview>()
    for (item in candidates.take(1500)) {
        val work = known[item.id] ?: continue
        if (item.type != work.type) continue
        val current = matches[item.id] ?: work
        matches[item.id] = current.copy(
            poster = item.reapplyCustomPosterUrl("").poster?.takeIf { it.isNotBlank() } ?: current.poster,
            popularity = current.popularity ?: item.popularity?.takeIf { it.isFinite() && it > 0 },
            imdbRating = current.imdbRating ?: item.imdbRating?.takeIf {
                val score = it.toDoubleOrNull()
                score != null && score > 0 && score <= 10
            },
            preferredMetaProviderKey = current.preferredMetaProviderKey ?: item.preferredMetaProviderKey,
            catalogMetaProviderKey = current.catalogMetaProviderKey ?: item.catalogMetaProviderKey,
        )
    }
    return if (matches.isEmpty()) this else copy(titles = titles.map { matches[it.id] ?: it })
}

private fun PublicCredits.items(source: CreditSource): List<MetaPreview> {
    if (source.titleId == null || source.titleType == null || source.titleName == null) return titles
    if (titles.any { it.id == source.titleId } || titles.isNotEmpty() && !imdb.matches(source.titleId)) return titles
    return titles + MetaPreview(source.titleId, source.titleType, source.titleName, poster = source.titlePoster)
}

internal fun PublicCredits.person(source: CreditSource, name: String): PersonDetail {
    val works = items(source)
    return PersonDetail(0, name, description, born, died, place, source.artwork, source.role,
        works.filter { it.type == "movie" }, works.filter { it.type == "series" }, mazePersonId)
}

internal fun PublicCredits.company(source: CreditSource, name: String, kind: TmdbEntityKind): TmdbEntityBrowseData {
    val rails = items(source).groupBy { it.type }.flatMap { (type, works) ->
        val media = if (type == "movie") TmdbEntityMediaType.MOVIE else TmdbEntityMediaType.TV
        buildList {
            val popular = works.filter { it.popularity != null }.sortedByDescending { it.popularity }
            val rated = works.filter { it.imdbRating != null }.sortedByDescending { it.imdbRating?.toDoubleOrNull() }
            if (popular.size > 1) add(TmdbEntityRail(media, TmdbEntityRailType.POPULAR, popular))
            if (rated.size > 1) add(TmdbEntityRail(media, TmdbEntityRailType.TOP_RATED, rated))
            add(TmdbEntityRail(media, TmdbEntityRailType.RECENT, works.sortedByDescending { it.rawReleaseDate ?: it.releaseInfo }))
        }
    }
    return TmdbEntityBrowseData(TmdbEntityHeader(0, kind, name, source.artwork, place, null, description), rails)
}
