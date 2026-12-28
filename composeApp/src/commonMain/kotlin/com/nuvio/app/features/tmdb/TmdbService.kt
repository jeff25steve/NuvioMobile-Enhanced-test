package com.nuvio.app.features.tmdb

import co.touchlab.kermit.Logger
import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

/** In-flight only: no retained responses, credentials or independent background work.
 * Each caller retains its own cancellation; followers retry admission only if their
 * transport leader was cancelled. Different URL/auth tuples never share a response.
 */
internal class TmdbInFlightRequests(private val maxEntries: Int = 64) {
    private val lock = SynchronizedObject()
    private val active = mutableMapOf<TmdbApplicationRequest, CompletableDeferred<String>>()

    suspend fun get(request: TmdbApplicationRequest, load: suspend () -> String): String {
        while (true) {
            currentCoroutineContext().ensureActive()
            var leader = false
            val flight = synchronized(lock) {
                active[request] ?: if (active.size < maxEntries) {
                    CompletableDeferred<String>().also {
                        active[request] = it
                        leader = true
                    }
                } else null
            }
            if (flight == null) return load()
            if (!leader) {
                try {
                    return flight.await()
                } catch (_: CancellationException) {
                    // A cancelled follower exits here; an independently active
                    // follower can replace the retired leader.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }

            try {
                val response = load()
                synchronized(lock) { active.remove(request) }
                flight.complete(response)
                return response
            } catch (failure: Throwable) {
                synchronized(lock) { active.remove(request) }
                flight.completeExceptionally(failure)
                throw failure
            }
        }
    }
}

private val tmdbInFlightRequests = TmdbInFlightRequests()

internal suspend fun httpGetTmdbText(request: TmdbApplicationRequest): String =
    tmdbInFlightRequests.get(request) {
        if (request.headers.isEmpty()) {
            httpGetText(request.url)
        } else {
            httpGetTextWithHeaders(request.url, request.headers)
        }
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

        val normalized = videoId
            .removePrefix("tmdb:")
            .removePrefix("movie:")
            .removePrefix("series:")
            .substringBefore(':')
            .substringBefore('/')
            .trim()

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
        val imdbId = body.imdbId?.trim()?.takeIf(String::isNotBlank) ?: return null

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
            val imdbId = line.substringAfter('=', "")
            if (key.isNotEmpty() && imdbId.startsWith("tt") && key !in tmdbToImdbCache) {
                tmdbToImdbCache[key] = imdbId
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
        val cacheKey = "$imdbId:$normalizedType"
        cacheMutex.withLock {
            imdbToTmdbCache[cacheKey]?.let {
                InAppLogger.debug("Metadata/TMDB", "cache hit imdbToTmdb key=$cacheKey")
                return it
            }
        }

        val body = fetch<TmdbFindResponse>(
            endpoint = "find/$imdbId",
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
                tmdbToImdbCache["$resultId:$normalizedType"] = imdbId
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
