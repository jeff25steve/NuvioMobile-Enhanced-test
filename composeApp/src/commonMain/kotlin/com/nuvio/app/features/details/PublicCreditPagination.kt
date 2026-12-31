package com.nuvio.app.features.details

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.*

private val pageQid = Regex("Q[1-9][0-9]{0,11}")
private val yearOnlyKey = Regex("[1-9][0-9]{3}")
private val groupedYearKey = Regex("[1-9][0-9]{3}-99-99")
private val dayKey = Regex("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")
private const val entityPrefix = "http://www.wikidata.org/entity/"

/** The provider's newest-first order: verified date/year, then exact work IRI. */
internal data class PublicCreditPageCursor(
    val releaseSortKey: String,
    val workQid: String,
) {
    fun isValid(): Boolean = pageQid.matches(workQid) &&
        (releaseSortKey.isEmpty() || yearOnlyKey.matches(releaseSortKey) ||
            dayKey.matches(releaseSortKey) && runCatching { LocalDate.parse(releaseSortKey) }.isSuccess)
}

internal data class PublicCreditPageRequest(
    val size: Int,
    val media: PublicCreditMedia? = null,
    val after: PublicCreditPageCursor? = null,
) {
    fun isValid(): Boolean = size in 1..300 && (after == null || after.isValid())
}

internal data class PublicCreditPageInfo(val nextCursor: PublicCreditPageCursor?)

internal data class PublicCreditPage(
    val credits: PublicCredits,
    /** Null means the provider returned no additional raw work, not a global title count. */
    val nextCursor: PublicCreditPageCursor?,
)

internal val publicCreditCursorOrder = compareByDescending<PublicCreditPageCursor> { it.releaseSortKey }
    .thenBy { it.workQid }

private fun JsonObject.pageBinding(key: String): String? =
    ((get(key) as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull

private fun String.exactWorkQid(): String? =
    takeIf { startsWith(entityPrefix) }?.removePrefix(entityPrefix)?.takeIf(pageQid::matches)

private fun rawSortKey(row: JsonObject): String? {
    if ("releaseKey" !in row) return ""
    val raw = row.pageBinding("releaseKey") ?: return null
    return when {
        groupedYearKey.matches(raw) -> raw.take(4)
        dayKey.matches(raw) && runCatching { LocalDate.parse(raw) }.isSuccess -> raw
        else -> null
    }
}

/**
 * The continuation belongs to raw unique work identities, not to the renderable
 * subset. A missing label or rejected conflicting code must not strand older
 * works. The extra sentinel is excluded from output and the preceding cursor.
 */
internal fun parsePublicCreditPage(
    body: String,
    exactSubject: String,
    request: PublicCreditPageRequest,
): PublicCreditPage? {
    if (!request.isValid() || !pageQid.matches(exactSubject)) return null
    return runCatching {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: return null
        val rows = (root["results"] as? JsonObject)?.get("bindings") as? JsonArray ?: return null
        if (rows.size > (request.size + 1) * 4 + 8) return null
        val header = mutableListOf<JsonObject>()
        val byWork = linkedMapOf<String, MutableList<JsonObject>>()
        for (entry in rows) {
            val row = entry as? JsonObject ?: return null
            val subject = row.pageBinding("subject") ?: return null
            if (subject != entityPrefix + exactSubject && subject != "https://www.wikidata.org/entity/$exactSubject") return null
            val work = row.pageBinding("work")
            if (work == null) {
                if ("work" in row || "code" in row || "type" in row || "releaseKey" in row) return null
                header.add(row)
                continue
            }
            val qid = work.exactWorkQid() ?: return null
            byWork.getOrPut(qid) { mutableListOf() }.add(row)
        }
        if (byWork.size > request.size + 1) return null
        val ordered = byWork.map { (work, records) ->
            val type = records.map { it.pageBinding("type") }.distinct().singleOrNull() ?: return null
            if (type != "movie" && type != "series") return null
            if (request.media != null && request.media.type != type) return null
            val date = records.map { rawSortKey(it) ?: return null }.distinct().singleOrNull() ?: return null
            PublicCreditPageCursor(date, work).also { cursor ->
                if (!cursor.isValid() || request.after?.let { publicCreditCursorOrder.compare(cursor, it) <= 0 } == true) return null
            }
        }.sortedWith(publicCreditCursorOrder)

        // The global graph filter should already reject duplicate IMDb claims;
        // fail closed locally as well, including conflicts with the sentinel.
        val ambiguousCodes = byWork.flatMap { (work, records) ->
            records.mapNotNull { row -> row.pageBinding("code")?.let { code -> code to work } }
        }.groupBy({ it.first }, { it.second }).filterValues { it.distinct().size > 1 }.keys
        val invalidWorks = byWork.filterValues { records ->
            val codes = records.map { it.pageBinding("code") }.distinct()
            codes.size != 1 || codes.singleOrNull() == null || codes.singleOrNull() in ambiguousCodes
        }.keys
        val displayed = ordered.take(request.size)
        val acceptedRows = header + displayed.flatMap { cursor ->
            if (cursor.workQid in invalidWorks) emptyList() else byWork.getValue(cursor.workQid)
        }
        val boundedBody = buildJsonObject {
            put("results", buildJsonObject { put("bindings", JsonArray(acceptedRows)) })
        }.toString()
        PublicCreditPage(
            credits = parseCredits(boundedBody, exactSubject),
            nextCursor = displayed.lastOrNull().takeIf { ordered.size > request.size },
        )
    }.getOrNull()
}
