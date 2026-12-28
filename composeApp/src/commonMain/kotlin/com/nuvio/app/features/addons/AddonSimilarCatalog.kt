package com.nuvio.app.features.addons

private val similarImdbId = Regex("tt[0-9]{7,10}")
internal fun isSimilarImdbTitleId(id: String): Boolean = similarImdbId.matches(id)

private val similarCatalogId = Regex("[A-Za-z0-9._:-]{1,128}")
private val similarNumericId = Regex("(tmdb|tvdb|tvmaze|mal|kitsu|anilist|anidb):([1-9][0-9]{0,9})")

/** Only declared, exact title identities qualify; no arbitrary addon-specific guesses. */
internal fun isEligibleSimilarTitleId(type: String, id: String): Boolean {
    if (type != "movie" && type != "series") return false
    if (isSimilarImdbTitleId(id)) return true
    val match = similarNumericId.matchEntire(id) ?: return false
    val namespace = match.groupValues[1]
    if (type != "series" && (namespace == "tvdb" || namespace == "tvmaze")) return false
    return match.groupValues[2].toIntOrNull()?.let { it > 0 } == true
}

/** A dynamic catalog is eligible only when its installed manifest explicitly advertises
 * the required similar input and matching title namespace. Never infer a provider URL. */
internal fun AddonManifest.similarCatalogFor(type: String, exactTitleId: String): AddonCatalog? {
    if (!isEligibleSimilarTitleId(type, exactTitleId) || type !in types) return null
    if (resources.none { it.name == "catalog" && type in it.types }) return null
    return catalogs.firstOrNull { catalog ->
        if (catalog.type != type || !similarCatalogId.matches(catalog.id) || catalog.id == "." || catalog.id == ".." ||
            !catalog.similarExtrasValid || catalog.idPrefixes.isEmpty() || catalog.idPrefixes.size > 32 || catalog.idPrefixes.any { it.isBlank() || it.length > 32 } ||
            catalog.idPrefixes.none { exactTitleId.startsWith(it) }) {
            return@firstOrNull false
        }
        val similar = catalog.extra.filter { it.name == "similar" }.singleOrNull()
            ?: return@firstOrNull false
        similar.isRequired && similar.options.size <= 64 &&
            similar.options.all { it.isNotBlank() && it.length <= 128 } &&
            (similar.options.isEmpty() || exactTitleId in similar.options) &&
            catalog.extra.none { it.name != "similar" && it.isRequired }
    }
}
