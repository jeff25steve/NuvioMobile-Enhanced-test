package com.nuvio.app.features.tmdb

import co.touchlab.kermit.Logger
import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal enum class TmdbAuthMode(val logValue: String) {
    V3_API_KEY("v3_api_key"),
    V4_BEARER("v4_bearer"),
}

internal data class TmdbApplicationRequest(
    val url: String,
    val headers: Map<String, String>,
    val authMode: TmdbAuthMode,
)

/** TMDB Read Access Tokens are compact JWTs; v3 API keys are not. */
internal fun isTmdbReadAccessToken(credential: String): Boolean {
    val segments = credential.trim().split('.')
    return segments.size == 3 && segments.all { segment ->
        segment.isNotEmpty() && segment.all { character ->
            character.isLetterOrDigit() || character == '-' || character == '_'
        }
    }
}

/** Builds either supported TMDB application-auth form without ever sending an empty api_key. */
internal fun buildTmdbRequest(
    endpoint: String,
    credential: String,
    query: Map<String, String> = emptyMap(),
): TmdbApplicationRequest? {
    val suppliedCredential = credential.trim()
    val hasBearerPrefix = suppliedCredential.startsWith("Bearer ", ignoreCase = true)
    val normalizedCredential = (
        if (hasBearerPrefix) suppliedCredential.substringAfter(' ').trim() else suppliedCredential
        ).takeIf(String::isNotBlank) ?: return null
    val useBearerAuth = hasBearerPrefix || isTmdbReadAccessToken(normalizedCredential)
    return TmdbApplicationRequest(
        url = buildTmdbUrl(
            endpoint = endpoint,
            apiKey = if (useBearerAuth) "" else normalizedCredential,
            query = query,
        ),
        headers = if (useBearerAuth) {
            mapOf("Authorization" to "Bearer $normalizedCredential")
        } else {
            emptyMap()
        },
        authMode = if (useBearerAuth) TmdbAuthMode.V4_BEARER else TmdbAuthMode.V3_API_KEY,
    )
}

internal suspend fun httpGetTmdbText(request: TmdbApplicationRequest): String =
    if (request.headers.isEmpty()) {
        httpGetText(request.url)
    } else {
        httpGetTextWithHeaders(request.url, request.headers)
    }

object TmdbService {
    private val log = Logger.withTag("TmdbService")
    private val json = Json { ignoreUnknownKeys = true }
    private val imdbToTmdbCache = linkedMapOf<String, String>()
    private val tmdbToImdbCache = linkedMapOf<String, String>()
    private val cacheMutex = Mutex()
    private const val MaxSavedImdbIds = 2000
    private var savedImdbIdsLoaded = false

    suspend fun ensureTmdbId(videoId: String, mediaType: String, fallbackImdbId: String? = null): String? {
        val credential = TmdbSettingsRepository.effectiveApiCredential()

        val normalized = normalizeTmdbInputId(videoId)

        if (normalized.isBlank()) return null
        if (normalized.all(Char::isDigit)) {
            InAppLogger.debug("Metadata/TMDB", "ensureTmdbId alreadyTmdb id=$normalized type=$mediaType")
            return normalized
        }
        if (normalized.startsWith("tt", ignoreCase = true)) {
            InAppLogger.debug("Metadata/TMDB", "ensureTmdbId imdb=$normalized type=$mediaType")
            return imdbToTmdb(imdbId = normalized, mediaType = mediaType, credential = credential)
        }

        val normalizedFallback = fallbackImdbId
            ?.trim()
            ?.substringBefore(':')
            ?.takeIf { it.startsWith("tt", ignoreCase = true) }
        if (normalizedFallback != null) {
            InAppLogger.debug("Metadata/TMDB", "ensureTmdbId fallbackImdb=$normalizedFallback type=$mediaType")
            return imdbToTmdb(imdbId = normalizedFallback, mediaType = mediaType, credential = credential)
        }

        return null
    }

    suspend fun tmdbToImdb(tmdbId: Int, mediaType: String): String? {
        val credential = TmdbSettingsRepository.effectiveApiCredential()

        val cacheKey = "$tmdbId:${normalizeMediaType(mediaType)}"
        cacheMutex.withLock {
            loadSavedImdbIds()
            tmdbToImdbCache[cacheKey]?.let {
                InAppLogger.debug("Metadata/TMDB", "cache hit tmdbToImdb key=$cacheKey")
                return it
            }
        }

        val endpoint = when (normalizeMediaType(mediaType)) {
            "tv" -> "tv/$tmdbId/external_ids"
            else -> "movie/$tmdbId/external_ids"
        }
        val body = fetch<TmdbExternalIdsResponse>(endpoint = endpoint, credential = credential) ?: return null
        val imdbId = body.imdbId?.trim()?.lowercase()?.takeIf(String::isNotBlank) ?: return null

        cacheMutex.withLock {
            tmdbToImdbCache[cacheKey] = imdbId
            imdbToTmdbCache["$imdbId:${normalizeMediaType(mediaType)}"] = tmdbId.toString()
            saveImdbIds()
        }
        InAppLogger.info("Metadata/TMDB", "tmdbToImdb tmdbId=$tmdbId type=${normalizeMediaType(mediaType)} imdb=$imdbId")
        return imdbId
    }

    /** Called with [cacheMutex] held: fills the in-memory cache with the ids saved on earlier launches. */
    private fun loadSavedImdbIds() {
        if (savedImdbIdsLoaded) return
        savedImdbIdsLoaded = true
        TmdbSettingsStorage.loadImdbIdCache()?.lineSequence()?.forEach { line ->
            val key = line.substringBefore('=', "")
            val imdbId = line.substringAfter('=', "").trim().lowercase()
            if (key.isNotEmpty() && imdbId.startsWith("tt") && key !in tmdbToImdbCache) {
                tmdbToImdbCache[key] = imdbId
                val reverseCacheKey = restoredImdbToTmdbCacheKey(key, imdbId)
                if (reverseCacheKey != null) {
                    imdbToTmdbCache[reverseCacheKey] = key.substringBefore(':')
                }
            }
        }
    }

    /** Called with [cacheMutex] held: keeps the newest ids for the next launch. */
    private fun saveImdbIds() {
        TmdbSettingsStorage.saveImdbIdCache(
            tmdbToImdbCache.entries
                .toList()
                .takeLast(MaxSavedImdbIds)
                .joinToString("\n") { "${it.key}=${it.value}" },
        )
    }

    private suspend fun imdbToTmdb(imdbId: String, mediaType: String, credential: TmdbApiCredential): String? {
        val normalizedType = normalizeMediaType(mediaType)
        val normalizedImdbId = imdbId.trim().lowercase()
        val cacheKey = "$normalizedImdbId:$normalizedType"
        cacheMutex.withLock {
            loadSavedImdbIds()
            imdbToTmdbCache[cacheKey]?.let {
                InAppLogger.debug("Metadata/TMDB", "cache hit imdbToTmdb key=$cacheKey")
                return it
            }
        }

        val body = fetch<TmdbFindResponse>(
            endpoint = "find/$normalizedImdbId",
            credential = credential,
            query = mapOf("external_source" to "imdb_id"),
        ) ?: return null

        val resultId = when (normalizedType) {
            "movie" -> body.movieResults.firstOrNull()?.id
            "tv" -> body.tvResults.firstOrNull()?.id
            else -> body.movieResults.firstOrNull()?.id ?: body.tvResults.firstOrNull()?.id
        }?.takeIf { it > 0 }?.toString()

        if (resultId != null) {
            cacheMutex.withLock {
                imdbToTmdbCache[cacheKey] = resultId
                tmdbToImdbCache["$resultId:$normalizedType"] = normalizedImdbId
                saveImdbIds()
            }
            InAppLogger.info("Metadata/TMDB", "imdbToTmdb imdb=$imdbId type=$normalizedType tmdb=$resultId")
        } else {
            log.d { "No TMDB ID found for $imdbId ($normalizedType)" }
            InAppLogger.debug("Metadata/TMDB", "no mapping imdb=$imdbId type=$normalizedType")
        }

        return resultId
    }

    private suspend inline fun <reified T> fetch(
        endpoint: String,
        credential: TmdbApiCredential,
        query: Map<String, String> = emptyMap(),
    ): T? {
        val request = buildTmdbRequest(endpoint = endpoint, credential = credential.value, query = query)
            ?: run {
                InAppLogger.info(
                    "Metadata/TMDB",
                    "GET skipped endpoint=$endpoint reason=missing_credential source=${credential.source}",
                )
                return null
            }
        InAppLogger.info(
            "Metadata/TMDB",
            "GET endpoint=$endpoint auth=${request.authMode.logValue} source=${credential.source} " +
                "url=${InAppLogger.redactUrl(request.url)}",
        )
        return runCatchingUnlessCancelled {
            val payload = httpGetTmdbText(request)
            InAppLogger.info("Metadata/TMDB", "GET endpoint=$endpoint ok chars=${payload.length}")
            json.decodeFromString<T>(payload)
        }.onFailure { error ->
            InAppLogger.warn(
                "Metadata/TMDB",
                "GET endpoint=$endpoint auth=${request.authMode.logValue} source=${credential.source} " +
                    "failed: ${InAppLogger.throwableSummary(error)}",
            )
        }.getOrNull()
    }

    internal fun normalizeMediaType(mediaType: String): String =
        when (mediaType.trim().lowercase()) {
            "movie", "film" -> "movie"
            "tv", "series", "show", "tvshow" -> "tv"
            else -> mediaType.trim().lowercase()
        }
}

internal fun normalizeTmdbInputId(videoId: String): String {
    val trimmed = videoId.trim()
    val withoutKnownPrefix = when {
        trimmed.startsWith("tmdb:", ignoreCase = true) -> trimmed.substringAfter(':')
        trimmed.startsWith("movie:", ignoreCase = true) -> trimmed.substringAfter(':')
        trimmed.startsWith("series:", ignoreCase = true) -> trimmed.substringAfter(':')
        else -> trimmed
    }
    return withoutKnownPrefix.substringBefore(':').substringBefore('/').trim()
}

internal fun restoredImdbToTmdbCacheKey(tmdbToImdbCacheKey: String, imdbId: String): String? {
    val separatorIndex = tmdbToImdbCacheKey.indexOf(':')
    if (separatorIndex <= 0 || separatorIndex == tmdbToImdbCacheKey.lastIndex) return null

    val tmdbId = tmdbToImdbCacheKey.substring(0, separatorIndex)
        .takeIf { value -> value.all(Char::isDigit) }
        ?: return null
    val mediaType = tmdbToImdbCacheKey.substring(separatorIndex + 1)
        .trim()
        .lowercase()
        .takeIf { it == "movie" || it == "tv" }
        ?: return null
    val normalizedImdbId = imdbId.trim().lowercase()
        .takeIf { value ->
            value.startsWith("tt") &&
                value.length > 2 &&
                value.substring(2).all(Char::isDigit)
        }
        ?: return null

    return "$normalizedImdbId:$mediaType"
}

internal fun buildTmdbUrl(
    endpoint: String,
    apiKey: String,
    query: Map<String, String> = emptyMap(),
): String {
    val params = linkedMapOf<String, String>()
    apiKey.trim().takeIf(String::isNotBlank)?.let { params["api_key"] = it }
    query.forEach { (key, value) ->
        if (value.isNotBlank()) {
            params[key] = value
        }
    }
    return buildString {
        append("https://api.themoviedb.org/3/")
        append(endpoint.removePrefix("/"))
        if (params.isNotEmpty()) {
            append("?")
            append(params.entries.joinToString("&") { (key, value) -> "$key=$value" })
        }
    }
}

@Serializable
private data class TmdbFindResponse(
    @SerialName("movie_results") val movieResults: List<TmdbExternalResult> = emptyList(),
    @SerialName("tv_results") val tvResults: List<TmdbExternalResult> = emptyList(),
)

@Serializable
private data class TmdbExternalResult(
    val id: Int,
)

@Serializable
private data class TmdbExternalIdsResponse(
    @SerialName("imdb_id") val imdbId: String? = null,
)
