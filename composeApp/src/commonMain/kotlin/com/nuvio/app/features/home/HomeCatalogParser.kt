package com.nuvio.app.features.home

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object HomeCatalogParser {
    private val json = Json {
        ignoreUnknownKeys = true
    }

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
    ): ParsedCatalogResponse {
        val root = json.parseToJsonElement(payload).jsonObject
        val metas = root.array("metas")
        val parsedItems = buildList {
            val seenKeys = mutableSetOf<String>()
            for (element in metas) {
                if (maxItems != null && size >= maxItems) break

                val meta = element as? JsonObject ?: continue
                val id = meta.string("id")
                val type = meta.string("type")
                val name = meta.string("name")

                if (id.isNullOrBlank() || type.isNullOrBlank() || name.isNullOrBlank()) {
                    continue
                }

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
                        genre.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() }
                    },
                    landscapePoster = landscapePoster,
                    runtime = meta.string("runtime")?.trim()?.takeIf { it.isNotBlank() },
                    status = meta.string("status")?.trim()?.takeIf { it.isNotBlank() },
                    alternateTitles = parseAlternateTitles(meta),
                )
                if (seenKeys.add(item.stableKey())) {
                    add(item)
                }
            }
        }
        return ParsedCatalogResponse(
            items = parsedItems,
            rawItemCount = metas.size,
        )
    }

    private fun parseAlternateTitles(meta: JsonObject): List<String> {
        val aliases = buildList {
            listOf("aliases", "alternateTitles", "alternativeTitles", "aka").forEach { key ->
                meta.array(key).mapNotNull { value ->
                    (value as? JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.contentOrNull
                        ?.trim()
                        ?.takeIf(String::isNotBlank)
                }.forEach(::add)
                (meta[key] as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.contentOrNull
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
                    ?.let(::add)
            }
            listOf("originalTitle", "originalName", "original_title", "original_name").forEach { key ->
                (meta[key] as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.contentOrNull
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
                    ?.let(::add)
            }
        }
        return aliases.asSequence().map { it.take(160) }.distinctBy { it.lowercase() }.take(8).toList()
    }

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

data class ParsedCatalogResponse(
    val items: List<MetaPreview>,
    val rawItemCount: Int,
)
