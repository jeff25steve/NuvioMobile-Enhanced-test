package com.nuvio.app.features.details

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

// AIOMetadata's advertised addon metadata format sends explicit native scales.
// Keep this independent of MDBList's fetched ratings and never consume row URLs.
private data class AddonRatingScale(
    val source: String,
    val scale: Int,
    val multiplier: Double = 1.0,
    val zeroIsValid: Boolean = false,
)

private val addonRatingScales = mapOf(
    "imdb" to AddonRatingScale("imdb", 10),
    "tmdb" to AddonRatingScale("tmdb", 10, multiplier = 10.0),
    "trakt" to AddonRatingScale("trakt", 100),
    "letterboxd" to AddonRatingScale("letterboxd", 5),
    "mal" to AddonRatingScale("mal", 10),
    "tomatoes" to AddonRatingScale("tomatoes", 100, zeroIsValid = true),
    "tomatoesAudience" to AddonRatingScale("audience", 100, zeroIsValid = true),
    "metacritic" to AddonRatingScale("metacritic", 100, zeroIsValid = true),
)

internal fun JsonObject.addonCriticRatings(): List<MetaExternalRating> {
    val extras = this["app_extras"] as? JsonObject ?: return emptyList()
    val rows = extras["ratings"] as? JsonArray ?: return emptyList()
    // Never truncate an oversized envelope and invent agreement from the prefix.
    if (rows.size > 32) return emptyList()
    val values = linkedMapOf<String, MetaExternalRating>()
    val conflicts = mutableSetOf<String>()
    for (element in rows) {
        val row = element as? JsonObject ?: continue
        val source = (row["source"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: continue
        val spec = addonRatingScales[source] ?: continue
        val scale = (row["scale"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        if (scale != spec.scale) continue
        val value = (row["value"] as? JsonPrimitive)?.takeUnless { it.isString }?.contentOrNull
            ?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it <= spec.scale &&
                (spec.zeroIsValid || it > 0.0) } ?: continue
        val rating = MetaExternalRating(spec.source, value * spec.multiplier)
        val previous = values[spec.source]
        if (previous == null) values[spec.source] = rating
        else if (previous != rating) conflicts.add(spec.source)
    }
    return values.values.filterNot { it.source in conflicts }
}
