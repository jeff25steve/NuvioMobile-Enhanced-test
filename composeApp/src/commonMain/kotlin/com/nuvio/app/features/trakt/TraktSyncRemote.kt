package com.nuvio.app.features.trakt

import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val TRAKT_BASE_URL = "https://api.trakt.tv"

internal class TraktSyncReadContext(
    val remote: TraktSyncRemote,
    val cacheBinding: String?,
    private val callerCurrent: () -> Boolean,
    private val authority: TraktLibraryReadAuthority? = null,
) {
    fun isCurrent(): Boolean = callerCurrent() && authority?.isCurrent() != false

    suspend fun requireCurrent() {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) throw CancellationException("Trakt sync read retired")
    }

    /** The auth fence precedes the repository's bounded generation/publication lock. */
    fun commitIfCurrent(action: () -> Unit): Boolean {
        var admitted = false
        fun publish() {
            if (callerCurrent()) {
                action()
                admitted = true
            }
        }
        if (authority == null) publish() else authority.runIfCurrent(::publish)
        return admitted
    }
}

internal interface TraktSyncRemote {
    suspend fun openRead(profileId: Int?, callerCurrent: () -> Boolean): TraktSyncReadContext =
        TraktSyncReadContext(this, null, callerCurrent).also { it.requireCurrent() }

    suspend fun fetchActivities(): TraktSyncActivities
    suspend fun fetchWatchedMovies(): List<TraktSyncMovie>
    suspend fun fetchWatchedShows(): List<TraktSyncShow>
    suspend fun fetchPlayback(): List<TraktSyncPlayback>
    suspend fun fetchDroppedShows(): List<TraktSyncMedia>
    suspend fun fetchRatings(): List<TraktSyncRating>
}
internal class TraktApiSyncRemote(
    private val pageClient: TraktWatchedPageClient = TraktWatchedPageClient(platformTraktWatchedHttpEngine),
    private val headers: suspend () -> Map<String, String>? = { TraktAuthRepository.authorizedHeaders() },
    private val captureAuthority: (suspend (Int, () -> Boolean) -> TraktLibraryReadAuthority?)? = null,
    private val requestCurrent: () -> Boolean = { true },
    private val requestPermits: Semaphore = Semaphore(MAX_CONCURRENT_REQUESTS),
) : TraktSyncRemote {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    /** One immutable credential capability for activities and every differential domain. */
    override suspend fun openRead(profileId: Int?, callerCurrent: () -> Boolean): TraktSyncReadContext {
        if (!callerCurrent()) throw CancellationException("Trakt sync read retired")
        val authority = if (captureAuthority != null) {
            val id = profileId ?: error("Missing Trakt sync profile")
            captureAuthority.invoke(id, callerCurrent) ?: throw IllegalStateException("Trakt is not connected")
        } else null
        val admittedHeaders = authority?.headers ?: requireHeaders()
        val current = { callerCurrent() && authority?.isCurrent() != false }
        val bound = TraktApiSyncRemote(
            pageClient = pageClient,
            headers = { admittedHeaders },
            requestCurrent = current,
            requestPermits = requestPermits,
        )
        return TraktSyncReadContext(bound, authority?.stamp?.cacheBinding, callerCurrent, authority)
            .also { it.requireCurrent() }
    }

    override suspend fun fetchActivities(): TraktSyncActivities {
        val response = get("$TRAKT_BASE_URL/sync/last_activities", requireHeaders())
        return json.decodeFromString<TraktLastActivitiesDto>(response.body).toSyncActivities()
    }

    override suspend fun fetchWatchedMovies(): List<TraktSyncMovie> =
        paged<TraktWatchedMovieDto>("/sync/watched/movies", WATCHED_PAGE_LIMIT, "extended=$WATCHED_MOVIES_EXTENDED")
            .mapNotNull(TraktWatchedMovieDto::toSyncMovie)

    override suspend fun fetchWatchedShows(): List<TraktSyncShow> =
        paged<TraktWatchedShowDto>("/sync/watched/shows", WATCHED_PAGE_LIMIT, "extended=$WATCHED_SHOWS_EXTENDED")
            .mapNotNull(TraktWatchedShowDto::toSyncShow)

    override suspend fun fetchPlayback(): List<TraktSyncPlayback> {
        val rows = paged<TraktPlaybackDto>("/sync/playback", PLAYBACK_PAGE_LIMIT)
            .mapNotNull(TraktPlaybackDto::toSyncPlayback)
        // The mixed endpoint returns movies and episodes. Preserve the old
        // typed lanes' movie-first order, stable within each media type.
        val (movies, episodes) = rows.partition { it.movie != null }
        return movies + episodes
    }

    override suspend fun fetchDroppedShows(): List<TraktSyncMedia> =
        paged<TraktHiddenItemDto>("/users/hidden/dropped", HIDDEN_PAGE_LIMIT, "type=show").mapNotNull { item ->
            val show = item.show ?: return@mapNotNull null
            val ids = show.ids?.toSyncIds() ?: return@mapNotNull null
            TraktSyncMedia(ids, show.title, show.year)
        }

    override suspend fun fetchRatings(): List<TraktSyncRating> =
        RATING_TYPES.inParallel { type ->
            paged<TraktRatingItemDto>("/sync/ratings/$type", RATINGS_PAGE_LIMIT)
                .mapNotNull(TraktRatingItemDto::toSyncRating)
        }

    private suspend fun requireHeaders(): Map<String, String> =
        headers() ?: throw IllegalStateException("Trakt is not connected")

    private suspend inline fun <reified T> paged(path: String, limit: Int, query: String? = null): List<T> {
        val authorization = requireHeaders()
        val first = get(pageUrl(path, limit, query, 1), authorization)
        val firstItems = json.decodeFromString<List<T>>(first.body)
        if (firstItems.isEmpty()) return firstItems
        val pageCount = first.headerInt("x-pagination-page-count")
        if (pageCount == null) {
            val items = firstItems.toMutableList()
            var page = 1
            var last = firstItems
            while (last.size >= limit) {
                page += 1
                if (page > MAX_PAGES) error("Trakt pagination exceeded $MAX_PAGES pages")
                last = json.decodeFromString<List<T>>(get(pageUrl(path, limit, query, page), authorization).body)
                items += last
            }
            return items
        }
        if (pageCount > MAX_PAGES) error("Trakt pagination exceeded $MAX_PAGES pages")
        if (pageCount <= 1) return firstItems
        val bodies = (2..pageCount).toList().inParallel { page ->
            listOf(get(pageUrl(path, limit, query, page), authorization).body)
        }
        return firstItems + bodies.flatMap { body -> json.decodeFromString<List<T>>(body) }
    }

    private fun pageUrl(path: String, limit: Int, query: String?, page: Int): String = buildString {
        append(TRAKT_BASE_URL).append(path).append("?page=").append(page).append("&limit=").append(limit)
        query?.let { append('&').append(it) }
    }

    private suspend fun get(url: String, authorization: Map<String, String>): RawHttpResponse =
        requestPermits.withPermit { pageClient.get(url, authorization, requestCurrent) }

    private suspend fun <A, B> List<A>.inParallel(block: suspend (A) -> List<B>): List<B> =
        coroutineScope { map { item -> async { block(item) } }.awaitAll().flatten() }

    private companion object {
        const val WATCHED_PAGE_LIMIT = 250
        const val PLAYBACK_PAGE_LIMIT = 250
        const val HIDDEN_PAGE_LIMIT = 250
        const val RATINGS_PAGE_LIMIT = 250
        const val MAX_CONCURRENT_REQUESTS = 4
        const val MAX_PAGES = 1_000
        const val WATCHED_MOVIES_EXTENDED = "full"
        const val WATCHED_SHOWS_EXTENDED = "full,progress"
        val RATING_TYPES = listOf("movies", "shows", "episodes")
    }
}

internal fun parseTraktTimestamp(value: String?): Long? =
    value?.takeIf(String::isNotBlank)?.let(::parseTraktIsoDateTimeToEpochMs)

private fun RawHttpResponse.headerInt(name: String): Int? =
    headers.entries
        .firstOrNull { (headerName, _) -> headerName.equals(name, ignoreCase = true) }
        ?.value
        ?.substringBefore(",")
        ?.trim()
        ?.toIntOrNull()

@Serializable
internal data class TraktSyncIdsDto(
    @SerialName("trakt") val trakt: Int? = null,
    @SerialName("slug") val slug: String? = null,
    @SerialName("imdb") val imdb: String? = null,
    @SerialName("tmdb") val tmdb: Int? = null,
    @SerialName("tvdb") val tvdb: Int? = null,
)

internal fun TraktSyncIdsDto.toSyncIds(): TraktSyncIds? =
    TraktSyncIds(
        trakt = trakt,
        slug = slug?.takeIf(String::isNotBlank),
        imdb = imdb?.takeIf(String::isNotBlank),
        tmdb = tmdb,
        tvdb = tvdb,
    ).takeIf(TraktSyncIds::hasAnyId)

internal fun TraktSyncIds.toDto(): TraktSyncIdsDto =
    TraktSyncIdsDto(trakt = trakt, slug = slug, imdb = imdb, tmdb = tmdb, tvdb = tvdb)

@Serializable
private data class TraktActivityGroupDto(
    @SerialName("watched_at") val watchedAt: String? = null,
    @SerialName("paused_at") val pausedAt: String? = null,
    @SerialName("hidden_at") val hiddenAt: String? = null,
    @SerialName("dropped_at") val droppedAt: String? = null,
    @SerialName("rated_at") val ratedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
private data class TraktLastActivitiesDto(
    @SerialName("all") val all: String? = null,
    @SerialName("movies") val movies: TraktActivityGroupDto? = null,
    @SerialName("episodes") val episodes: TraktActivityGroupDto? = null,
    @SerialName("shows") val shows: TraktActivityGroupDto? = null,
    @SerialName("watchlist") val watchlist: TraktActivityGroupDto? = null,
    @SerialName("lists") val lists: TraktActivityGroupDto? = null,
) {
    fun toSyncActivities() = TraktSyncActivities(
        all = all,
        moviesWatchedAt = movies?.watchedAt,
        moviesPausedAt = movies?.pausedAt,
        episodesWatchedAt = episodes?.watchedAt,
        episodesPausedAt = episodes?.pausedAt,
        showsHiddenAt = shows?.hiddenAt,
        showsDroppedAt = shows?.droppedAt,
        watchlistUpdatedAt = watchlist?.updatedAt,
        listsUpdatedAt = lists?.updatedAt,
        moviesRatedAt = movies?.ratedAt,
        showsRatedAt = shows?.ratedAt,
        episodesRatedAt = episodes?.ratedAt,
    )
}

@Serializable
private data class TraktSyncMediaDto(
    @SerialName("title") val title: String? = null,
    @SerialName("year") val year: Int? = null,
    @SerialName("runtime") val runtime: Int? = null,
    @SerialName("ids") val ids: TraktSyncIdsDto? = null,
)

@Serializable
private data class TraktSyncEpisodeDto(
    @SerialName("season") val season: Int? = null,
    @SerialName("number") val number: Int? = null,
    @SerialName("title") val title: String? = null,
    @SerialName("ids") val ids: TraktSyncIdsDto? = null,
)

@Serializable
private data class TraktWatchedMovieDto(
    @SerialName("plays") val plays: Int? = null,
    @SerialName("last_watched_at") val lastWatchedAt: String? = null,
    @SerialName("movie") val movie: TraktSyncMediaDto? = null,
) {
    fun toSyncMovie(): TraktSyncMovie? {
        val movie = movie ?: return null
        val ids = movie.ids?.toSyncIds() ?: return null
        return TraktSyncMovie(
            media = TraktSyncMedia(ids, movie.title, movie.year, movie.runtime?.takeIf { it > 0 }),
            plays = plays ?: 1,
            lastWatchedAtMs = parseTraktTimestamp(lastWatchedAt),
        )
    }
}

@Serializable
private data class TraktWatchedEpisodeDto(
    @SerialName("number") val number: Int? = null,
    @SerialName("plays") val plays: Int? = null,
    @SerialName("last_watched_at") val lastWatchedAt: String? = null,
)

@Serializable
private data class TraktWatchedSeasonDto(
    @SerialName("number") val number: Int? = null,
    @SerialName("episodes") val episodes: List<TraktWatchedEpisodeDto>? = null,
)

@Serializable
private data class TraktWatchedShowDto(
    @SerialName("plays") val plays: Int? = null,
    @SerialName("last_watched_at") val lastWatchedAt: String? = null,
    @SerialName("reset_at") val resetAt: String? = null,
    @SerialName("show") val show: TraktSyncMediaDto? = null,
    @SerialName("seasons") val seasons: List<TraktWatchedSeasonDto>? = null,
) {
    fun toSyncShow(): TraktSyncShow? {
        val show = show ?: return null
        val ids = show.ids?.toSyncIds() ?: return null
        return TraktSyncShow(
            media = TraktSyncMedia(ids, show.title, show.year, show.runtime?.takeIf { it > 0 }),
            plays = plays ?: 0,
            lastWatchedAtMs = parseTraktTimestamp(lastWatchedAt),
            resetAtMs = parseTraktTimestamp(resetAt),
            episodes = seasons.orEmpty().flatMap { season ->
                val seasonNumber = season.number ?: return@flatMap emptyList()
                season.episodes.orEmpty().mapNotNull { episode ->
                    TraktSyncEpisode(
                        season = seasonNumber,
                        number = episode.number ?: return@mapNotNull null,
                        plays = episode.plays ?: 1,
                        lastWatchedAtMs = parseTraktTimestamp(episode.lastWatchedAt),
                    )
                }
            },
        )
    }
}

@Serializable
private data class TraktPlaybackDto(
    @SerialName("id") val id: Long? = null,
    @SerialName("progress") val progress: Float? = null,
    @SerialName("paused_at") val pausedAt: String? = null,
    @SerialName("movie") val movie: TraktSyncMediaDto? = null,
    @SerialName("show") val show: TraktSyncMediaDto? = null,
    @SerialName("episode") val episode: TraktSyncEpisodeDto? = null,
) {
    fun toSyncPlayback(): TraktSyncPlayback? {
        val id = id ?: return null
        val pausedAtMs = parseTraktTimestamp(pausedAt) ?: return null
        val progress = progress?.takeIf(Float::isFinite)?.coerceIn(0f, 100f) ?: return null
        val movieIds = movie?.ids?.toSyncIds()
        if (movie != null && movieIds != null) {
            return TraktSyncPlayback(id, progress, pausedAtMs, movie = TraktSyncMedia(movieIds, movie.title, movie.year))
        }
        val show = show ?: return null
        val showIds = show.ids?.toSyncIds() ?: return null
        val episode = episode ?: return null
        return TraktSyncPlayback(
            id = id,
            progress = progress,
            pausedAtMs = pausedAtMs,
            show = TraktSyncMedia(showIds, show.title, show.year),
            episode = TraktSyncPlaybackEpisode(
                season = episode.season ?: return null,
                number = episode.number ?: return null,
                title = episode.title,
                traktId = episode.ids?.trakt,
            ),
        )
    }
}

@Serializable
private data class TraktHiddenItemDto(
    @SerialName("show") val show: TraktSyncMediaDto? = null,
)

@Serializable
private data class TraktRatingItemDto(
    @SerialName("rated_at") val ratedAt: String? = null,
    @SerialName("rating") val rating: Int? = null,
    @SerialName("type") val type: String? = null,
    @SerialName("movie") val movie: TraktSyncMediaDto? = null,
    @SerialName("show") val show: TraktSyncMediaDto? = null,
    @SerialName("episode") val episode: TraktSyncEpisodeDto? = null,
) {
    fun toSyncRating(): TraktSyncRating? {
        val value = rating?.takeIf { it in 1..10 } ?: return null
        val ratedAtMs = parseTraktTimestamp(ratedAt)
        movie?.takeIf { type == null || type == "movie" }?.let { movie ->
            val ids = movie.ids?.toSyncIds() ?: return null
            return TraktSyncRating(TraktRatingType.MOVIE, TraktSyncMedia(ids, movie.title, movie.year), value, ratedAtMs)
        }
        val show = show ?: return null
        val media = TraktSyncMedia(show.ids?.toSyncIds() ?: return null, show.title, show.year)
        if (type == "episode" || (type == null && episode != null)) {
            val episode = episode ?: return null
            return TraktSyncRating(
                type = TraktRatingType.EPISODE,
                media = media,
                rating = value,
                ratedAtMs = ratedAtMs,
                season = episode.season ?: return null,
                number = episode.number ?: return null,
            )
        }
        if (type != null && type != "show") return null
        return TraktSyncRating(TraktRatingType.SHOW, media, value, ratedAtMs)
    }
}
