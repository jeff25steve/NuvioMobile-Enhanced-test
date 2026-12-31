package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEntityKind
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val mazeBinding = if (kind == CreditKind.PERSON)
        """BIND(IF(BOUND(?maze), ENCODE_FOR_URI(STR(?maze)), "!") AS ?encodedMaze)""" else ""
    val mazeProjection = if (kind == CreditKind.PERSON) """
        (GROUP_CONCAT(DISTINCT ?encodedMaze; separator="|") AS ?mazeIds)
        (COUNT(DISTINCT ?encodedMaze) AS ?mazeCount)
    """.trimIndent() else ""

    // Name-only clicks come from the cast row. A same-name director or writer is not evidence
    // of this actor's identity; explicit provider identities can still bridge crew credits.
    val relation = if (kind == CreditKind.PERSON) "wdt:P161" else kind.relation
    // The title-candidate subquery exposes ambiguity before any relationship filtering.
    // Group every subject's localized aliases before the sentinel. Large casts
    // must not exhaust the row budget merely by having multiple valid names.
    // Encode each alias independently so punctuation cannot change membership;
    // the clicked name remains local and is never part of the provider request.
    // A raw ! is never emitted by ENCODE_FOR_URI (it becomes %21). Use that
    // private absence marker to keep optional aggregate inputs fully bound;
    // counts and the decoder reject a mixed absent/present group.
    return PublicCreditIdentityRequest(
        query = """
            SELECT ?title ?lookup ?subject
                (GROUP_CONCAT(DISTINCT ?encodedLabel; separator="|") AS ?labels)
                (COUNT(DISTINCT ?encodedLabel) AS ?labelCount)
                $mazeProjection WHERE {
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
              BIND(IF(BOUND(?label), ENCODE_FOR_URI(STR(?label)), "!") AS ?encodedLabel)
              $mazeBinding
            } GROUP BY ?title ?lookup ?subject LIMIT 251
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

private const val MAX_GROUPED_CREDIT_VALUES = 512
private const val MAX_GROUPED_CREDIT_PACKED_CHARS = 128 * 1024
private const val MAX_GROUPED_CREDIT_VALUE_CHARS = 8_192

private fun Char.uriHexDigit(): Int = when (this) {
    in '0'..'9' -> this - '0'
    in 'A'..'F' -> this - 'A' + 10
    in 'a'..'f' -> this - 'a' + 10
    else -> -1
}

/** Decode the exact ENCODE_FOR_URI contract, including strict UTF-8. Never treat '+' as space. */
private fun String.decodeCreditGroupValue(): String? {
    if (length > MAX_GROUPED_CREDIT_VALUE_CHARS) return null
    val bytes = ByteArray(length)
    var input = 0
    var output = 0
    while (input < length) {
        val c = this[input++]
        bytes[output++] = when {
            c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-._~" -> c.code.toByte()
            c == '%' -> {
                if (input + 2 > length) return null
                val high = this[input++].uriHexDigit()
                val low = this[input++].uriHexDigit()
                if (high < 0 || low < 0) return null
                ((high shl 4) or low).toByte()
            }
            else -> return null
        }
    }
    return runCatching { bytes.decodeToString(0, output, throwOnInvalidSequence = true) }
        .getOrNull()?.takeIf { it.length <= 2048 }
}

/** Reject truncated/duplicated values when the provider's grouped count disagrees. */
private fun JsonObject.creditGroupValues(valuesKey: String, countKey: String): List<String>? {
    val count = creditIdentityBinding(countKey)?.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1..MAX_GROUPED_CREDIT_VALUES } ?: return null
    val packed = creditIdentityBinding(valuesKey) ?: return null
    if (packed.length > MAX_GROUPED_CREDIT_PACKED_CHARS) return null
    val raw = packed.split('|', limit = count + 1)
    if (raw.size != count) return null
    // A raw ! marks an absent optional value only; encoded %21 is a real label.
    if (raw == listOf("!")) return emptyList()
    if ("!" in raw) return null
    val decoded = raw.map { it.decodeCreditGroupValue() ?: return null }
    return decoded.takeIf { it.toSet().size == count }
}

private data class GroupedCreditIdentityRow(
    val record: JsonObject,
    val subject: String?,
    val labels: List<String>,
    val mazeIds: List<String>,
)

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

    var groupedRows: List<GroupedCreditIdentityRow>? = null
    val matched = if (request.localClickedName != null) {
        if (records.size >= 251) return source
        val titles = records.map { it.creditIdentityBinding("title")?.creditIdentitySubject() ?: return source }
        if (titles.distinct().singleOrNull() == null) return source
        val parsed = records.map { row ->
            if (row.containsKey("label") || row.containsKey("maze")) return source
            val subject = row.creditIdentityBinding("subject")?.creditIdentitySubject()
            val labels = row.creditGroupValues("labels", "labelCount") ?: return source
            val mazeIds = if (kind == CreditKind.PERSON || row.containsKey("mazeIds") || row.containsKey("mazeCount")) {
                row.creditGroupValues("mazeIds", "mazeCount") ?: return source
            } else emptyList()
            if (subject == null && (row.containsKey("subject") || labels.isNotEmpty() || mazeIds.isNotEmpty())) return source
            if (kind != CreditKind.PERSON && mazeIds.isNotEmpty()) return source
            GroupedCreditIdentityRow(row, subject, labels, mazeIds)
        }
        // The grouped query returns exactly one row per subject of the unique title.
        if (parsed.map { it.subject }.distinct().size != parsed.size) return source
        groupedRows = parsed
        parsed.filter { group -> group.labels.any { it.trim().equals(request.localClickedName, ignoreCase = true) } }
            .map { it.record }
    } else records
    val subjects = matched.map { it.creditIdentityBinding("subject")?.creditIdentitySubject() ?: return source }
    val subject = subjects.distinct().singleOrNull() ?: return source
    if (request.expectedSubject != null && request.expectedSubject != subject) return source

    val maze = if (kind == CreditKind.PERSON && source.mazeId?.let { it > 0 } != true) {
        // For a local name match, inspect every returned alias row for this same subject.
        val values = groupedRows?.filter { it.subject == subject }?.flatMap { it.mazeIds }?.distinct()
            ?: records.filter { it.creditIdentityBinding("subject")?.creditIdentitySubject() == subject }
                .mapNotNull { it.creditIdentityBinding("maze") }.distinct()
        // Multiple or malformed claims are not a usable secondary identity.
        values.singleOrNull()?.toIntOrNull()?.takeIf { it > 0 }
    } else null

    return source.copy(wikiId = subject, mazeId = maze ?: source.mazeId)
}

/** Only a structurally valid empty SPARQL SELECT can establish absence of a mapping. */
private fun verifiedEmptyExplicitMapping(body: String, request: PublicCreditIdentityRequest): Boolean {
    if (request.expectedLookup == null || request.expectedSubject != null || request.localClickedName != null) return false
    val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return false
    // An ASK result (or a mixed ASK/SELECT envelope) is not evidence of an empty SELECT.
    if (root.containsKey("boolean")) return false
    val variables = (root["head"] as? JsonObject)?.get("vars") as? JsonArray ?: return false
    val names = variables.map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull ?: return false }
    if (names.size != 3 || names.toSet() != setOf("subject", "lookup", "maze")) return false
    val rows = (root["results"] as? JsonObject)?.get("bindings") as? JsonArray ?: return false
    return rows.isEmpty()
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
    val resolved = runCatching { parseCreditIdentity(body, source, kind, request) }.getOrDefault(source)
    if (resolved != source || kind == CreditKind.PERSON || source.wikiId != null ||
        tmdbId == null || tmdbId <= 0 || !verifiedEmptyExplicitMapping(body, request)
    ) return resolved

    // A genuinely absent external-company/network mapping is not a contradictory identity.
    // Reuse the exact origin relationship + locally unique label proof, never a global name search.
    val origin = creditIdentityFromTitle(source, kind, clickedName, language) ?: return source
    currentCoroutineContext().ensureActive()
    val originBody = load(origin.query) ?: return source
    currentCoroutineContext().ensureActive()
    return runCatching { parseCreditIdentity(originBody, source, kind, origin) }.getOrDefault(source)
}
