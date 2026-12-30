package com.nuvio.app.features.home

import com.nuvio.app.features.details.genreNamesFromLinks
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal object HomeCatalogParser {
    private val json = Json {
        ignoreUnknownKeys = true
    }
    private val alternateTitleKeys = listOf("aliases", "alternateTitles", "alternativeTitles", "aka")
    private val originalTitleKeys = listOf("originalTitle", "originalName", "original_title", "original_name")

    fun parseCatalog(
        payload: String,
        maxItems: Int? = null,
    ): List<MetaPreview> {
        return parseCatalogResponse(
            payload = payload,
            maxItems = maxItems,
        ).items
    }

    fun parseCatalogResponse(
        payload: String,
        maxItems: Int? = null,
    ): ParsedCatalogResponse = project(readMetas(payload), maxItems)

    /**
     * Exists only for consumers of the same unfinished transport request. A limited
     * Home row and an unrestricted catalog can share the JSON tree without forcing
     * either consumer to materialize the other's rich metadata projection.
     */
    internal class SharedPayload(payload: String) {
        private val metas by lazy { readMetas(payload) }
        private val lock = SynchronizedObject()
        private val projections = mutableMapOf<Int?, Lazy<ParsedCatalogResponse>>()

        fun project(maxItems: Int?): ParsedCatalogResponse {
            // Share exact projections. Retain at most two (preview/full), even if
            // a provider has consumers requesting several different limits.
            // The costly parse/projection runs outside this admission lock.
            val projection = synchronized(lock) {
                projections[maxItems] ?: if (projections.size < 2) {
                    lazy { project(metas, maxItems) }.also { projections[maxItems] = it }
                } else {
                    null
                }
            }
            return projection?.value ?: project(metas, maxItems)
        }
    }

    private fun readMetas(payload: String): JsonArray =
        json.parseToJsonElement(payload).jsonObject.array("metas")

    /** Optional dynamic catalog entries require real JSON string identities, not coerced values. */
    fun parseStrictTitleCards(payload: String, maxItems: Int): List<MetaPreview> =
        project(readMetas(payload), maxItems, strictIdentity = true).items

    private fun project(
        metas: JsonArray,
        maxItems: Int?,
        strictIdentity: Boolean = false,
    ): ParsedCatalogResponse {
        val parsedItems = buildList {
            val seenKeys = mutableSetOf<String>()
            for (element in metas) {
                if (maxItems != null && size >= maxItems) break

                val meta = element as? JsonObject ?: continue
                fun identity(field: String): String? =
                    if (strictIdentity) {
                        (meta[field] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                    } else {
                        meta.string(field)
                    }

                val id = identity("id")
                val type = identity("type")
                val name = identity("name")

                if (id.isNullOrBlank() || type.isNullOrBlank() || name.isNullOrBlank()) {
                    continue
                }

                if (strictIdentity && (name.length > 512 || name.any { it.isUnsafeDynamicTitleCharacter() })) continue

                // First valid identity wins. Avoid materializing the rich payload
                // of duplicates whose result would only be discarded.
                if (!seenKeys.add(metaPreviewStableKey(type, id))) continue

                val landscapePoster = meta.artworkUrl("landscapePoster")
                val item = MetaPreview(
                    id = id,
                    type = type,
                    name = name,
                    poster = meta.artworkUrl("poster"),
                    banner = meta.artworkUrl("banner")
                        ?: meta.artworkUrl("background")
                        ?: landscapePoster,
                    logo = meta.artworkUrl("logo"),
                    posterShape = meta.string("posterShape").toPosterShape(),
                    description = meta.string("description"),
                    releaseInfo = meta.string("releaseInfo"),
                    rawReleaseDate = meta.string("released"),
                    imdbRating = meta.string("imdbRating"),
                    genres = meta.array("genres").mapNotNull { genre ->
                        (genre as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    }.ifEmpty { meta.genreNamesFromLinks() },
                    landscapePoster = landscapePoster,
                    runtime = meta.string("runtime")?.trim()?.takeIf { it.isNotBlank() },
                    status = meta.string("status")?.trim()?.takeIf { it.isNotBlank() },
                    ageRating = meta.ageRating(),
                    language = meta.nonBlankText("language"),
                    alternateTitles = parseAlternateTitles(meta),
                )
                add(item)
            }
        }
        return ParsedCatalogResponse(
            items = parsedItems,
            rawItemCount = metas.size,
        )
    }

    private fun parseAlternateTitles(meta: JsonObject): List<String> {
        // Most catalogue previews have no aliases. Avoid constructing a lazy
        // pipeline (or a result list) when none of the relevant keys exist.
        if (alternateTitleKeys.none { it in meta } && originalTitleKeys.none { it in meta }) return emptyList()
        val values = sequence<JsonElement> {
            for (key in alternateTitleKeys) {
                when (val value = meta[key]) {
                    is JsonArray -> yieldAll(value)
                    is JsonPrimitive -> yield(value)
                    else -> Unit
                }
            }
            for (key in originalTitleKeys) {
                val value = meta[key] as? JsonPrimitive ?: continue
                yield(value)
            }
        }
        return boundedAlternateTitles(
            values.mapNotNull { value ->
                (value as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.contentOrNull
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
            },
        )
    }

    // Catalog previews support the same certification precedence as detailed metadata.
    private fun JsonObject.ageRating(): String? {
        nonBlankText("ageRating")?.let { return it }
        val extras = this["app_extras"] as? JsonObject ?: return null
        return extras.nonBlankText("certificationLocal") ?: extras.nonBlankText("certification")
    }

    private fun JsonObject.nonBlankText(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)
            ?.contentOrNull?.trim()?.takeIf(String::isNotBlank)

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.artworkUrl(name: String): String? =
        string(name)?.trim()?.takeIf(String::isNotBlank)

    private fun JsonObject.array(name: String): JsonArray =
        this[name] as? JsonArray ?: JsonArray(emptyList())

    private fun String?.toPosterShape(): PosterShape =
        when (this?.lowercase()) {
            "square" -> PosterShape.Square
            "landscape" -> PosterShape.Landscape
            else -> PosterShape.Poster
        }
}

/** Consume only enough candidates for the visible unique alias projection. */
internal fun boundedAlternateTitles(candidates: Sequence<String>): List<String> =
    candidates.map { it.take(160) }.distinctBy { it.lowercase() }.take(8).toList()

data class ParsedCatalogResponse(
    val items: List<MetaPreview>,
    val rawItemCount: Int,
)


private fun Char.isUnsafeDynamicTitleCharacter(): Boolean =
    code <= 0x1f || code in 0x7f..0x9f || code == 0x061c ||
        code in 0x200e..0x200f || code in 0x202a..0x202e || code in 0x2066..0x2069
