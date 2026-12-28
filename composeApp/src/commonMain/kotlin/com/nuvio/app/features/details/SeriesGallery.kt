package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlinx.serialization.json.*
import kotlin.math.abs

internal fun MetaDetails.needsSeriesGallery(settings: TmdbSettings): Boolean =
    type == "series" && settings.enabled && settings.useArtwork &&
        (poster.isNullOrBlank() || background.isNullOrBlank() || background == poster)

internal fun MetaDetails.galleryId(settings: TmdbSettings): Int? =
    tvMazeShowId?.takeIf { it > 0 && needsSeriesGallery(settings) }

private val galleryUrl = Regex("""https://static\.tvmaze\.com/uploads/images/[A-Za-z0-9_-]+/(?:[0-9]+/)?[A-Za-z0-9_-]+\.(?:jpg|jpeg|png|webp)""")
private data class GalleryImage(val url: String, val width: Int, val shapeError: Double, val primary: Boolean)

internal fun MetaDetails.withSeriesGallery(body: String, settings: TmdbSettings): MetaDetails {
    if (galleryId(settings) == null) return this
    val entries = Json.parseToJsonElement(body) as? JsonArray ?: return this
    fun best(kind: String, targetWidth: Int, aspect: Double): String? =
        entries.asSequence().take(500).filterIsInstance<JsonObject>().mapNotNull { item ->
            if ((item["type"] as? JsonPrimitive)?.content != kind) return@mapNotNull null
            val original = (item["resolutions"] as? JsonObject)?.get("original") as? JsonObject ?: return@mapNotNull null
            val url = (original["url"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            if (url.length > 512 || !galleryUrl.matches(url)) return@mapNotNull null
            val width = (original["width"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val height = (original["height"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            if (width !in targetWidth / 3..4096 || height !in 300..4096) return@mapNotNull null
            val error = abs(width.toDouble() / height / aspect - 1)
            if (error > 0.18) return@mapNotNull null
            GalleryImage(url, width, error, (item["main"] as? JsonPrimitive)?.booleanOrNull == true)
        }.minWithOrNull(
            compareByDescending<GalleryImage> { minOf(it.width, targetWidth) }
                .thenByDescending { it.primary }
                .thenBy { it.shapeError }
                .thenBy { it.width }
                .thenBy { it.url },
        )?.url

    return copy(
        background = if (background.isNullOrBlank() || background == poster) {
            best("background", 1920, 16.0 / 9) ?: background
        } else background,
        poster = if (poster.isNullOrBlank()) best("poster", 900, 2.0 / 3) ?: poster else poster,
    )
}
