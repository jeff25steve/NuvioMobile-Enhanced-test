package com.nuvio.app.features.details

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Stremio's meta links supersede the legacy genres array. Only their display
 * names are evidence here; this projection never retains or follows targets.
 */
internal fun JsonObject.genreNamesFromLinks(): List<String> {
    val links = this["links"] as? JsonArray ?: return emptyList()
    val seen = mutableSetOf<String>()
    return buildList {
        for (index in 0 until minOf(links.size, 128)) {
            val row = links[index] as? JsonObject ?: continue
            val category = row.genreLinkText("category") ?: continue
            if (category.length > 32 || !category.trim().equals("Genres", ignoreCase = true)) continue
            val rawName = row.genreLinkText("name") ?: continue
            if (rawName.length > 160 || rawName.any(Char::isUnsafeGenreLinkCharacter)) continue
            val name = rawName.trim().takeIf(String::isNotBlank) ?: continue
            val target = row.genreLinkText("url") ?: continue
            if (target.isBlank()) continue
            if (seen.add(name.lowercase())) {
                add(name)
                if (size == 16) break
            }
        }
    }
}

private fun JsonObject.genreLinkText(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull

private fun Char.isUnsafeGenreLinkCharacter(): Boolean =
    code <= 0x1f || code in 0x7f..0x9f || code == 0x061c ||
        code in 0x200e..0x200f || code in 0x202a..0x202e || code in 0x2066..0x2069
