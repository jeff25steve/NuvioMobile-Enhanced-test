package com.nuvio.app.features.addons

import com.nuvio.app.features.details.normalizeHttpUrl
import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.home.MetaPreview

/** Project only declared title identities from a bounded installed-provider response. */
internal fun parseAddonSimilarCatalog(
    payload: String,
    requestedType: String,
    excludedIds: Set<String>,
    manifest: AddonManifest,
): List<MetaPreview> {
    if (requestedType != "movie" && requestedType != "series") return emptyList()
    val key = manifest.voiceSearchProviderKey()
    return HomeCatalogParser.parseStrictTitleCards(payload, maxItems = 64)
        .filter { item ->
            isEligibleSimilarTitleId(item.type, item.id) &&
                !(item.id in excludedIds && (item.type == requestedType || isSimilarImdbTitleId(item.id)))
        }
        .map { item ->
            item.copy(
                poster = safeSimilarArtwork(item.poster),
                banner = safeSimilarArtwork(item.banner),
                logo = safeSimilarArtwork(item.logo),
                landscapePoster = safeSimilarArtwork(item.landscapePoster),
                catalogMetaProviderKey = key,
                preferredMetaProviderKey = key.takeIf {
                    manifest.supportsResource("meta", item.type, item.id)
                },
            )
        }
}

private fun safeSimilarArtwork(raw: String?): String? {
    val value = raw?.takeIf {
        it.length <= 2048 &&
            it.none { c ->
                c == '\\' || c.code <= 0x1f || c.code in 0x7f..0x9f || c.code == 0x061c ||
                    c.code in 0x200e..0x200f || c.code in 0x202a..0x202e || c.code in 0x2066..0x2069
            } && !unsafeEncodedArtworkCharacter.containsMatchIn(it)
    } ?: return null
    val normalized = normalizeHttpUrl(value) ?: return null
    if (!normalized.startsWith("https://", ignoreCase = true)) return null
    val authority = normalized.substring(8).substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it !in ".-:[]" }) return null
    return normalized
}

private val unsafeEncodedArtworkCharacter = Regex("%(?:[01][0-9a-f]|7f|5c)", RegexOption.IGNORE_CASE)
