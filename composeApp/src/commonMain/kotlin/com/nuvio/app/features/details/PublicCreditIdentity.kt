package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEntityKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A fading detail screen must not borrow a later page's origin even if they share a credit. */
internal fun MetaDetails?.personCreditOrigin(type: String, id: String, person: MetaPerson): MetaDetails? =
    takeIf { meta -> meta != null && isMetaForRequestedItem(meta, type, id) && person in meta.cast }

internal fun MetaDetails?.companyCreditOrigin(
    type: String,
    id: String,
    company: MetaCompany,
    kind: TmdbEntityKind,
): MetaDetails? =
    takeIf { meta ->
        meta != null && isMetaForRequestedItem(meta, type, id) &&
            company in if (kind == TmdbEntityKind.NETWORK) meta.networks else meta.productionCompanies
    }

private val publicCreditQid = Regex("Q[1-9][0-9]{0,11}")

/** Only an exact public external ID can bridge an identity; never a name or title lookup. */
internal data class PublicCreditIdentityRequest(
    val query: String,
    val expectedSubject: String? = null,
    val expectedLookup: String? = null,
    val localClickedName: String? = null,
) {
    override fun toString(): String = "PublicCreditIdentityRequest"
}

internal fun creditIdentityRequest(
    source: CreditSource,
    kind: CreditKind,
    tmdbId: Int?,
    clickedName: String? = null,
    language: String = "en",
): PublicCreditIdentityRequest? {
    val knownWiki = source.wikiId?.takeIf(publicCreditQid::matches)
    val knownMaze = source.mazeId?.takeIf { it > 0 }
    if (knownWiki != null) {
        if (kind != CreditKind.PERSON || knownMaze != null) return null
        // Wikidata P11449 is the TVmaze person identifier, not a show or title identifier.
        return PublicCreditIdentityRequest(
            query = """
                SELECT DISTINCT ?subject ?maze WHERE {
                  VALUES ?subject { wd:$knownWiki }
                  OPTIONAL { ?subject wdt:P11449 ?maze. }
                } LIMIT 2
            """.trimIndent(),
            expectedSubject = knownWiki,
        )
    }

    // Existing verified TVmaze person identity takes precedence over a secondary provider hint.
    val (property, identifier) = if (kind == CreditKind.PERSON && knownMaze != null) {
        "P11449" to knownMaze
    } else {
        val id = tmdbId?.takeIf { it > 0 }
            ?: return creditIdentityFromTitle(source, kind, clickedName, language)
        when (kind) {
            CreditKind.PERSON -> "P4985"
            CreditKind.COMPANY -> "P11806"
            CreditKind.NETWORK -> "P13128"
        } to id
    }
    val maze = if (kind == CreditKind.PERSON) "OPTIONAL { ?subject wdt:P11449 ?maze. }" else ""
    // Limit distinct subject candidates before optional IDs can multiply the rows.
    return PublicCreditIdentityRequest(
        query = """
            SELECT DISTINCT ?subject ?lookup ?maze WHERE {
              { SELECT DISTINCT ?subject ?lookup WHERE {
                VALUES ?lookup { "$identifier" }
                ?subject wdt:$property ?lookup.
              } LIMIT 2 }
              $maze
            }
        """.trimIndent(),
        expectedLookup = identifier.toString(),
    )
}

/** A label is matched locally against confirmed credits of this exact originating title. */
private fun creditIdentityFromTitle(
    source: CreditSource,
    kind: CreditKind,
    clickedName: String?,
    language: String,
): PublicCreditIdentityRequest? {
    val name = clickedName?.trim()?.takeIf { it.isNotBlank() && it.length <= 512 } ?: return null
    val rawTitle = source.titleId?.trim().orEmpty()
    if (source.titleType != "movie" && source.titleType != "series") return null
    val namespace = rawTitle.substringBefore(':').lowercase()
    val recognizedNamespace = namespace in setOf("imdb", "tmdb", "tvdb")
    val title = if (recognizedNamespace) "$namespace:${rawTitle.substringAfter(':')}" else rawTitle
    val recognizedTitle = recognizedNamespace || rawTitle.startsWith("tt", ignoreCase = true)
    val imdbPattern = Regex("tt[0-9]{7,10}")
    val imdbTitle = title.removePrefix("imdb:").takeIf(imdbPattern::matches)
    val alias = source.verifiedOriginImdbId?.takeIf(imdbPattern::matches)
    if (source.verifiedOriginImdbId != null && alias == null) return null
    if (imdbTitle != null && alias != null && imdbTitle != alias) return null
    val (property, identifier) = when {
        imdbTitle != null -> "P345" to imdbTitle
        title.matches(Regex("tvdb:[1-9][0-9]{0,9}")) && source.titleType == "series" ->
            "P4835" to title.substringAfter(':')
        title.matches(Regex("tmdb:[1-9][0-9]{0,9}")) -> when (source.titleType) {
            "movie" -> "P4947"
            "series" -> "P4983"
            else -> return null
        } to title.substringAfter(':')
        // Never reinterpret a malformed known namespace or episode route as an opaque addon ID.
        recognizedTitle -> return null
        // Only custom/non-public routing IDs need the separately verified IMDb alias.
        alias != null -> "P345" to alias
        else -> return null
    }
    val lang = language.substringBefore('-').lowercase().takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
    val maze = if (kind == CreditKind.PERSON) "OPTIONAL { ?subject wdt:P11449 ?maze. }" else ""
    // Name-only clicks come from the cast row. A same-name director or writer is not evidence
    // of this actor's identity; explicit provider identities can still bridge crew credits.
    val relation = if (kind == CreditKind.PERSON) "wdt:P161" else kind.relation
    // The title-candidate subquery exposes ambiguity before any relationship filtering.
    // The final cap is a fail-closed sentinel, not a sampled identity match.
    return PublicCreditIdentityRequest(
        query = """
            SELECT DISTINCT ?title ?lookup ?subject ?label ?maze WHERE {
              { SELECT DISTINCT ?title ?lookup WHERE {
                VALUES ?lookup { "$identifier" }
                ?title wdt:$property ?lookup.
              } LIMIT 2 }
              OPTIONAL {
                ?title $relation ?subject.
                ?subject (rdfs:label|skos:altLabel) ?label.
                FILTER(LANGMATCHES(LANG(?label), "$lang") || LANGMATCHES(LANG(?label), "en") || LANG(?label) = "mul")
                $maze
              }
            } LIMIT 251
        """.trimIndent(),
        expectedLookup = identifier,
        localClickedName = name,
    )
}

private fun JsonObject.creditIdentityBinding(key: String): String? =
    ((get(key) as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull

private fun String.creditIdentitySubject(): String? {
    val prefix = when {
        startsWith("http://www.wikidata.org/entity/") -> "http://www.wikidata.org/entity/"
        startsWith("https://www.wikidata.org/entity/") -> "https://www.wikidata.org/entity/"
        else -> return null
    }
    return removePrefix(prefix).takeIf(publicCreditQid::matches)
}

internal fun parseCreditIdentity(
    body: String,
    source: CreditSource,
    kind: CreditKind,
    request: PublicCreditIdentityRequest,
): CreditSource {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: return source
    val rows = (root["results"] as? JsonObject)?.get("bindings") as? JsonArray ?: return source
    if (rows.isEmpty()) return source
    val records = rows.map { it as? JsonObject ?: return source }

    if (request.expectedLookup != null &&
        records.any { it.creditIdentityBinding("lookup") != request.expectedLookup }) return source

    val matched = if (request.localClickedName != null) {
        if (records.size >= 251) return source
        val titles = records.map { it.creditIdentityBinding("title")?.creditIdentitySubject() ?: return source }
        if (titles.distinct().singleOrNull() == null) return source
        records.filter { row ->
            row.creditIdentityBinding("label")?.trim()?.equals(request.localClickedName, ignoreCase = true) == true
        }
    } else records
    val subjects = matched.map { it.creditIdentityBinding("subject")?.creditIdentitySubject() ?: return source }
    val subject = subjects.distinct().singleOrNull() ?: return source
    if (request.expectedSubject != null && request.expectedSubject != subject) return source

    val maze = if (kind == CreditKind.PERSON && source.mazeId?.let { it > 0 } != true) {
        // For a local name match, inspect every returned alias row for this same subject.
        val values = records.filter { it.creditIdentityBinding("subject")?.creditIdentitySubject() == subject }
            .mapNotNull { it.creditIdentityBinding("maze") }.distinct()
        // Multiple or malformed claims are not a usable secondary identity.
        values.singleOrNull()?.toIntOrNull()?.takeIf { it > 0 }
    } else null

    return source.copy(wikiId = subject, mazeId = maze ?: source.mazeId)
}

internal suspend fun resolveCreditIdentity(
    source: CreditSource,
    kind: CreditKind,
    tmdbId: Int?,
    clickedName: String? = null,
    language: String = "en",
    load: suspend (String) -> String?,
): CreditSource {
    val request = creditIdentityRequest(source, kind, tmdbId, clickedName, language) ?: return source
    val body = load(request.query) ?: return source
    // Parsing has no suspension; network cancellation is deliberately not swallowed.
    return runCatching { parseCreditIdentity(body, source, kind, request) }.getOrDefault(source)
}
