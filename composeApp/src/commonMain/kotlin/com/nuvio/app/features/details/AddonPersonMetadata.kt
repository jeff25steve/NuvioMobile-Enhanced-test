package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonPersonMetaLease
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.addons.supportsPersonMetaRequest
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val PERSON_META_MAX_BYTES = 1_048_576
private const val PERSON_META_MAX_CREDITS = 2_000
private const val PERSON_META_TIMEOUT_MS = 10_000L // Same budget as installed add-on title metadata.
private val creditId = Regex("[A-Za-z0-9][A-Za-z0-9:_.-]{0,255}")
private val isoDay = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val releaseYear = Regex("[0-9]{4}")
private val personCreditImdbId = Regex("tt[0-9]{7,10}")

/** Only the two exact public IMDb spellings are aliases. Keep opaque and episode IDs intact. */
private fun String.personCreditIdentity(): String =
    removePrefix("imdb:").takeIf(personCreditImdbId::matches) ?: this

/** Person identity is independent of credit acquisition; the provider's order is not a popularity score. */
internal data class AddonPersonMetadataResult(
    val person: PersonDetail,
    val providerKey: String,
    val orderedCredits: List<MetaPreview>,
    val isCurrent: () -> Boolean = { true },
) {
    override fun toString(): String = "AddonPersonMetadataResult"
}

internal object AddonPersonMetadata {
    suspend fun fetch(
        personId: Int,
        owner: MetadataAccessOwner?,
        preferredProviderKey: String? = null,
    ): AddonPersonMetadataResult? = loadAddonPersonMetadata(
        personId = personId,
        owner = owner,
        preferredProviderKey = preferredProviderKey,
        allowed = {
            val settings = TmdbSettingsRepository.snapshot()
            settings.useCredits && OpenMetadata.enabled(settings)
        },
        capture = AddonRepository::capturePersonMetaLease,
        load = { manifest, requestId, admitBeforeExecute ->
            val response = httpRequestRaw(
                method = "GET",
                url = buildAddonResourceUrl(manifest.transportUrl, "meta", "person", requestId),
                headers = mapOf("Accept" to "application/json"),
                body = "",
                followRedirects = false,
                maxResponseBodyBytes = PERSON_META_MAX_BYTES,
                admitBeforeExecute = admitBeforeExecute,
            )
            response.body.takeIf { response.status == 200 && !it.endsWith("\n...[truncated]") }
        },
    )
}

/** Exactly one captured provider per explicit request. No name search or provider cascade. */
internal suspend fun loadAddonPersonMetadata(
    personId: Int,
    owner: MetadataAccessOwner?,
    preferredProviderKey: String?,
    allowed: () -> Boolean,
    capture: (String, String?) -> AddonPersonMetaLease?,
    load: suspend (AddonManifest, String, () -> Boolean) -> String?,
): AddonPersonMetadataResult? = withTimeoutOrNull(PERSON_META_TIMEOUT_MS) {
    if (personId <= 0 || owner?.isCurrent() != true || !allowed()) return@withTimeoutOrNull null
    val requestId = "tmdb:$personId"
    val lease = capture(requestId, preferredProviderKey) ?: return@withTimeoutOrNull null
    fun current() = owner.isCurrent() && lease.isCurrent() && allowed()
    if (!current() || !supportsPersonMetaRequest(lease.manifest, requestId)) return@withTimeoutOrNull null
    val payload = try {
        load(lease.manifest, requestId, ::current)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } ?: return@withTimeoutOrNull null
    if (!current()) return@withTimeoutOrNull null
    val key = lease.manifest.voiceSearchProviderKey()
    val result = withContext(Dispatchers.Default) { parseAddonPersonMetadata(payload, personId, key) }
        ?: return@withTimeoutOrNull null
    if (!current()) return@withTimeoutOrNull null
    result.copy(isCurrent = ::current)
}

private fun JsonObject.personText(name: String, max: Int = 512): String? =
    (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull
        ?.trim()?.takeIf { it.isNotBlank() && it.length <= max }

private fun JsonObject.personArtwork(name: String): String? =
    normalizeHttpUrl(personText(name, 4_096))

private fun String?.personDay(): String? {
    val value = this ?: return null
    if (value.length < 10 || (value.length > 10 && value[10] != 'T' && value[10] != ' ')) return null
    val day = value.take(10).takeIf(isoDay::matches) ?: return null
    return day.takeIf { it.take(4).toIntOrNull() in 1000..9999 && runCatching { LocalDate.parse(it) }.isSuccess }
}

/** Decode the advertised person meta protocol; exact requested identity is authoritative, never a name match. */
internal fun parseAddonPersonMetadata(
    payload: String,
    personId: Int,
    providerKey: String,
): AddonPersonMetadataResult? {
    if (personId <= 0 || payload.length > PERSON_META_MAX_BYTES || payload.endsWith("\n...[truncated]")) return null
    val root = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return null
    val meta = root["meta"] as? JsonObject ?: return null
    if (meta.personText("id") != "tmdb:$personId" || meta.personText("type") != "person") return null
    val name = meta.personText("name") ?: return null
    val rawIds = meta["ids"]
    if (rawIds != null && rawIds != JsonNull) {
        val ids = rawIds as? JsonObject ?: return null
        val tmdb = ids["tmdb"]
        if (tmdb != null && (tmdb as? JsonPrimitive)?.contentOrNull != personId.toString()) return null
    }
    val rawCredits = meta["credits"]
    val credits = when (rawCredits) {
        null, JsonNull -> JsonArray(emptyList())
        is JsonArray -> rawCredits
        else -> return null
    }
    if (credits.size > PERSON_META_MAX_CREDITS) return null
    val ordered = mutableListOf<MetaPreview>()
    val seen = mutableSetOf<Pair<String, String>>()
    val identityPositions = mutableMapOf<Pair<String, String>, Int>()
    for (element in credits) {
        val row = element as? JsonObject ?: continue
        val type = row.personText("type")?.takeIf { it == "movie" || it == "series" } ?: continue
        val id = row.personText("id", 256)?.takeIf(creditId::matches) ?: continue
        val title = row.personText("name") ?: continue
        if (!seen.add(type to id)) continue
        val day = row.personText("released").personDay()
        val year = (row["year"] as? JsonPrimitive)?.contentOrNull?.takeIf { releaseYear.matches(it) && it.toIntOrNull() in 1000..9999 }
        val item = MetaPreview(
            id = id, type = type, name = title,
            poster = row.personArtwork("poster"),
            banner = row.personArtwork("background"),
            description = row.personText("description", 8_192),
            releaseInfo = row.personText("releaseInfo") ?: year ?: day?.take(4),
            rawReleaseDate = day,
            preferredMetaProviderKey = providerKey,
            catalogMetaProviderKey = providerKey,
        )
        val identity = type to id.personCreditIdentity()
        val previous = identityPositions[identity]
        if (previous == null) {
            identityPositions[identity] = ordered.size
            ordered += item
        } else {
            // Different exact IMDb spellings from the same admitted provider
            // are the same typed title. Keep its first route, order and facts,
            // filling only missing artwork already supplied by the duplicate.
            val original = ordered[previous]
            ordered[previous] = original.copy(
                poster = original.poster ?: item.poster,
                banner = original.banner ?: item.banner,
            )
        }
    }
    val person = PersonDetail(
        tmdbId = personId,
        name = name,
        biography = meta.personText("description", 20_000),
        birthday = meta.personText("birthday").personDay(),
        deathday = meta.personText("deathday").personDay(),
        placeOfBirth = meta.personText("birthPlace"),
        profilePhoto = meta.personArtwork("poster"),
        knownFor = null,
        movieCredits = ordered.filter { it.type == "movie" },
        tvCredits = ordered.filter { it.type == "series" },
    )
    return AddonPersonMetadataResult(person, providerKey, ordered)
}
