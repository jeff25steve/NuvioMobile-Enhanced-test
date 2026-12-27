package com.nuvio.app.features.details

private const val TRAILER_DESCRIPTION_LIMIT = 512

/** Descriptions are plain provider text for a single card subtitle, never another playback URL. */
internal fun boundedTrailerDescription(raw: String?, name: String?): String? {
    val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
    if (value == name?.trim()) return null
    val bounded = value.take(TRAILER_DESCRIPTION_LIMIT)
    // Keep a surrogate pair intact if the description is truncated at its boundary.
    return (if (bounded.lastOrNull()?.let { it in '\uD800'..'\uDBFF' } == true) bounded.dropLast(1) else bounded)
        .trimEnd().takeIf(String::isNotBlank)
}

private fun String.asTrailerSubtitle(): String =
    lineSequence().map(String::trim).filter(String::isNotBlank).joinToString(" • ")

internal fun MetaTrailer.trailerSubtitleLabel(): String? {
    val description = boundedTrailerDescription(description, displayName ?: name)
        ?.asTrailerSubtitle()?.takeIf(String::isNotBlank)
    val title = (displayName ?: name).asTrailerSubtitle()
    return description?.takeIf { it != title }
        ?: publishedAt?.take(4)?.takeIf(String::isNotBlank)
}

/** The first trailer for each key still owns every existing field and list position. */
internal fun mergeTrailersWithDescriptions(
    primary: List<MetaTrailer>,
    secondary: List<MetaTrailer>,
): List<MetaTrailer> {
    val byKey = LinkedHashMap<String, MetaTrailer>()
    fun add(trailer: MetaTrailer) {
        val existing = byKey[trailer.key]
        if (existing == null) {
            byKey[trailer.key] = trailer
        } else if (existing.description.isNullOrBlank()) {
            val description = boundedTrailerDescription(trailer.description, existing.displayName ?: existing.name)
            if (description != null) byKey[trailer.key] = existing.copy(description = description)
        }
    }
    primary.forEach(::add)
    secondary.forEach(::add)
    return byKey.values.toList()
}
