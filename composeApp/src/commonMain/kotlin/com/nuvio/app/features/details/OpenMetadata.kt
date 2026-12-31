package com.nuvio.app.features.details

import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import io.ktor.util.date.GMTDate
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/** Visible detail requests only. No addon URLs, headers, title searches or account identifiers. */
internal object OpenMetadata {
    private val client by lazy { createApiHttpClient() }
    private val responses = PublicResponseCache()

    fun clearResponses() = responses.clear()

    private val wiki = Origin()
    private val maze = Origin()
    private val commons = Origin()
    private const val MazeHost = "https://api.tvmaze.com"

    fun enabled(s: TmdbSettings): Boolean {
        if (!s.enabled || TmdbSettingsRepository.effectiveApiKey().isNotBlank()) return false
        PlayerSettingsRepository.ensureLoaded()
        return !PlayerSettingsRepository.uiState.value.privateViewingEnabled
    }

    fun supports(meta: MetaDetails, requestId: String, s: TmdbSettings): Boolean =
        (meta.type == "movie" || meta.type == "series") &&
            ((meta.publicTvdbTitle(requestId) != null && (mazeQuery(meta, s) != null || meta.galleryId(s) != null)) ||
                meta.publicTitleId(requestId) != null ||
                (meta.id == requestId && meta.imdbId.isNullOrBlank() && publicTmdbProperty(meta.type, requestId) != null)) &&
            enabled(s) && (s.useMoreLikeThis || needsWiki(meta, s) || mazeQuery(meta, s) != null || meta.galleryId(s) != null ||
                (meta.publicTitleId(requestId) != null && meta.hasCatalogGaps(s)))

    suspend fun resolveTitle(
        type: String,
        id: String,
        owner: MetadataAccessOwner,
        isCurrentOwner: () -> Boolean,
    ): String? {
        val property = publicTmdbProperty(type, id) ?: return null
        fun stillAllowed(): Boolean =
            owner.isCurrent() && isCurrentOwner() && enabled(TmdbSettingsRepository.snapshot())
        if (!stillAllowed()) return null
        val query = """SELECT DISTINCT ?code WHERE { ?item wdt:$property "${id.substringAfter(':')}"; wdt:P345 ?code. } LIMIT 2"""
        val response = wiki.fetch(
            "https://query.wikidata.org/sparql?format=json&query=" + query.encodeURLParameter(),
            isCurrentOwner = ::stillAllowed,
            cacheOwner = owner,
        ) ?: return null
        if (!stillAllowed()) return null
        return runCatching { mappedImdbId(response) }.getOrNull()?.takeIf { stillAllowed() }
    }

    // Details previously admitted requested network facts even for a populated network list.
    // Preserve that relation/artwork opportunity without adding network-only requests.
    fun needsWiki(meta: MetaDetails, s: TmdbSettings) =
        s.useCredits || s.useProductions || (s.useNetworks && (meta.networks.isEmpty() || s.useDetails)) ||
            meta.needsPublicLanguage(s) || meta.needsPublicCountry(s) || meta.needsPublicMovieRuntime(s) ||
            meta.needsPublicGenres(s) || meta.needsPublicMovieRelease(s) ||
            (meta.type == "movie" && s.useCollections && meta.collectionItems.isEmpty())

    // null skips both requests. An empty query requests only the show itself.
    fun mazeQuery(meta: MetaDetails, s: TmdbSettings): String? {
        if (!s.enabled || meta.type != "series") return null
        val embeds = buildList {
            if (s.useCredits) add("cast")
            if (s.useSeasonPosters) add("seasons")
            if ((s.useEpisodes || s.useEpisodeRatings) && meta.videos.any { video ->
                    video.season != null && video.episode != null &&
                        ((s.useEpisodeRatings && video.rating == null) ||
                            (s.useEpisodes && (video.runtime == null || video.overview.isNullOrBlank() ||
                                video.thumbnail.isNullOrBlank())))
                }) add("episodes")
        }
        if (embeds.isNotEmpty()) return embeds.joinToString("&", prefix = "?") { "embed[]=$it" }
        val needsShow = (s.useNetworks && meta.networks.isEmpty()) ||
            (s.useArtwork && (meta.poster.isNullOrBlank() || (meta.needsSeriesGallery(s) && meta.galleryId(s) == null))) ||
            (s.useDetails && (meta.status.isNullOrBlank() || meta.language.isNullOrBlank() || meta.runtime.isNullOrBlank())) ||
            (s.useBasicInfo && (meta.description.isNullOrBlank() || meta.runtime.isNullOrBlank() ||
                meta.releaseInfo.isNullOrBlank() || meta.genres.isEmpty()))
        return if (needsShow) "" else null
    }

    suspend fun enrich(
        meta: MetaDetails,
        preferred: suspend () -> MetaDetails,
        requestId: String,
        s: TmdbSettings,
        owner: MetadataAccessOwner,
        isCurrentOwner: () -> Boolean,
        onProgress: suspend (MetaDetails) -> Unit,
    ): MetaDetails = coroutineScope {
        fun requestCurrent(): Boolean = owner.isCurrent() && isCurrentOwner()
        fun publicCurrent(): Boolean = requestCurrent() && enabled(TmdbSettingsRepository.snapshot())
        suspend fun preferredWithoutPublic(): MetaDetails {
            if (!requestCurrent()) return meta
            val result = preferred()
            return if (requestCurrent()) result else meta
        }
        if (!requestCurrent()) return@coroutineScope meta
        fun relatedAllowed(): Boolean = requestCurrent() && s.useMoreLikeThis && AddonRelatedMetadata.allowed()
        fun hasRelatedSource(base: MetaDetails): Boolean =
            relatedAllowed() && base.moreLikeThis.isEmpty() &&
                AddonRelatedMetadata.hasEligibleSource(base.type, base.exactAddonRelatedSeeds(requestId))
        suspend fun fetchRelated(base: MetaDetails): AddonRelatedResult? {
            if (base.moreLikeThis.isNotEmpty() || !relatedAllowed()) return null
            val exactSeeds = base.exactAddonRelatedSeeds(requestId)
            if (exactSeeds.isEmpty()) return null
            return AddonRelatedMetadata.fetch(
                base.type, exactSeeds, base.exactAddonRelatedExclusions(requestId), owner, ::relatedAllowed,
            )
        }
        fun applyRelated(base: MetaDetails, result: AddonRelatedResult?): MetaDetails =
            if (relatedAllowed() && result?.isCurrent() == true && result.items.isNotEmpty()) {
                base.copy(moreLikeThis = result.items, moreLikeThisSource = MoreLikeThisSource.ADDON, moreLikeThisHasMore = false,
                    addonRelatedSeed = result.exactTitleId)
            } else base

        if (!supports(meta, requestId, s) || !publicCurrent()) {
            val result = preferredWithoutPublic()
            if (!hasRelatedSource(result)) return@coroutineScope result
            onProgress(result)
            return@coroutineScope applyRelated(result, fetchRelated(result))
        }

        // The structured progressive provider child writes this once. Its completion is
        // awaited before the parent reads it, so losing public permission never discards
        // independently authorized provider enrichment or re-runs that request.
        var preferredOnly = meta
        fun fallback(): MetaDetails = if (requestCurrent()) preferredOnly else meta
        val pictures = mutableMapOf<Pair<String, String>, String>()
        val catalog = HomeRepository.uiState.value.sections.asSequence().flatMap { it.items }
        val query = mazeQuery(meta, s)
        val needFacts = needsWiki(meta, s)
        val filled = progressiveMetadata(
            meta, s, catalog,
            resolve = {
                if (!publicCurrent()) null else {
                    meta.publicTitleId(requestId) ?: meta.publicTvdbTitle(requestId)
                        ?: if (needFacts || query != null) resolveTitle(meta.type, requestId, owner, ::requestCurrent) else null
                }
            },
            preferred = { preferredWithoutPublic().also { preferredOnly = it } },
            show = { id ->
                val lookup = mazeLookupParameter(id)
                if (query == null || lookup == null || !publicCurrent()) null else withTimeoutOrNull(5_500L) {
                    val location = maze.fetch(
                        "$MazeHost/lookup/shows?$lookup",
                        locationOnly = true,
                        isCurrentOwner = ::publicCurrent,
                        cacheOwner = owner,
                    ) ?: return@withTimeoutOrNull null
                    if (!publicCurrent() || !location.startsWith("$MazeHost/shows/")) return@withTimeoutOrNull null
                    val number = location.removePrefix("$MazeHost/shows/").toIntOrNull()
                        ?.takeIf { it > 0 } ?: return@withTimeoutOrNull null
                    maze.fetch(
                        "$MazeHost/shows/$number$query",
                        isCurrentOwner = ::publicCurrent,
                        cacheOwner = owner,
                    )?.takeIf { publicCurrent() }?.let { number to it }
                }
            },
            facts = { id ->
                if (needFacts && !id.startsWith("tvdb:") && publicCurrent()) wiki.fetch(
                    "https://query.wikidata.org/sparql?format=json&query=" + wikiQuery(meta, id, s).encodeURLParameter(),
                    isCurrentOwner = ::publicCurrent,
                    cacheOwner = owner,
                )?.takeIf { publicCurrent() } else null
            },
            pictures = pictures,
            onProgress = { partial -> if (publicCurrent()) onProgress(partial) },
        )
        if (!publicCurrent()) return@coroutineScope fallback()
        val details = if (s.useMoreLikeThis && filled.moreLikeThis.isEmpty()) {
            filled.withLocalRelated(catalog, verifiedImdbId = filled.publicTitleId(requestId))
        } else filled
        // Publish the already available local fallback before an optional installed-provider request.
        // Artwork remains independent; a slow related catalog can never delay its progress.
        val related = if (hasRelatedSource(filled)) {
            onProgress(details)
            async { fetchRelated(filled) }
        } else null
        suspend fun finish(result: MetaDetails): MetaDetails {
            if (!publicCurrent()) {
                related?.cancel()
                return fallback()
            }
            if (related?.isCompleted == false && result != details) onProgress(result)
            if (!publicCurrent()) {
                related?.cancel()
                return fallback()
            }
            val optional = related?.await()
            return if (publicCurrent()) applyRelated(result, optional) else fallback()
        }
        val files = details.missingPictures(s, pictures)
        val galleryId = details.galleryId(s)
        if (!publicCurrent()) return@coroutineScope finish(details)
        if (files.isEmpty() && galleryId == null) return@coroutineScope finish(details)
        if (related == null) onProgress(details)
        if (!publicCurrent()) return@coroutineScope finish(details)
        if (galleryId == null) {
            val result = fetchCommons(details, files, owner, ::publicCurrent)
            return@coroutineScope finish(result)
        }

        // Never hold the base page or attribution up for an optional artwork request.
        val gallery = async {
            val body = if (publicCurrent()) withTimeoutOrNull(2_200L) {
                maze.fetch(
                    "$MazeHost/shows/$galleryId/images",
                    isCurrentOwner = ::publicCurrent,
                    cacheOwner = owner,
                )
            } else null
            if (body == null || !publicCurrent()) details else runCatching { details.withSeriesGallery(body, s) }.getOrDefault(details)
        }
        if (files.isEmpty()) {
            val result = gallery.await()
            return@coroutineScope finish(result)
        }
        val portraits = async { fetchCommons(details, files, owner, ::publicCurrent) }
        val first = select {
            gallery.onAwait { it }
            portraits.onAwait { it }
        }
        if (publicCurrent() && first != details && (!gallery.isCompleted || !portraits.isCompleted)) onProgress(first)
        val artwork = gallery.await()
        val result = portraits.await().copy(background = artwork.background, poster = artwork.poster)
        finish(result)
    }

    private suspend fun fetchCommons(
        details: MetaDetails,
        files: Map<Pair<String, String>, String>,
        owner: MetadataAccessOwner,
        isCurrentOwner: () -> Boolean,
    ): MetaDetails {
        if (!isCurrentOwner()) return details
        val titles = files.values.distinct().joinToString("|") { "File:$it" }.encodeURLParameter()
        val url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=250" +
            "&iiextmetadatafilter=LicenseShortName%7CAttributionRequired%7CCopyrighted%7CArtist%7CLicenseUrl&titles=$titles"
        val response = commons.fetch(url, isCurrentOwner = isCurrentOwner, cacheOwner = owner) ?: return details
        if (!isCurrentOwner()) return details
        return runCatching { details.withCommons(response, files) }.getOrDefault(details)
    }

    private fun creditAllowed(kind: CreditKind): Boolean {
        val settings = TmdbSettingsRepository.snapshot()
        val creditEnabled = when (kind) {
            CreditKind.COMPANY -> settings.useProductions
            CreditKind.NETWORK -> settings.useNetworks
            CreditKind.PERSON -> settings.useCredits
        }
        return creditEnabled && enabled(settings)
    }

    /**
     * Resolve only public, exact provider identifiers admitted by the clicked credit.
     * Keep the original route/presentation if a provider has no unique mapping.
     */
    suspend fun resolveCreditSource(
        source: CreditSource,
        kind: CreditKind,
        tmdbId: Int?,
        clickedName: String?,
        owner: MetadataAccessOwner?,
    ): CreditSource {
        val currentOwner = owner?.takeIf { it.isCurrent() } ?: return source
        val language = TmdbSettingsRepository.snapshot().language
        if (creditIdentityRequest(source, kind, tmdbId, clickedName, language) == null) return source
        fun stillAllowed(): Boolean = currentOwner.isCurrent() && creditAllowed(kind)
        if (!stillAllowed()) return source
        return withContext(Dispatchers.Default) {
            // The route captured this local owner before asynchronous work; never reacquire it here.
            if (!stillAllowed()) return@withContext source
            val resolved = resolveCreditIdentity(source, kind, tmdbId, clickedName, language) { query ->
                if (!stillAllowed()) null else wiki.fetch(
                    "https://query.wikidata.org/sparql?format=json&query=" + query.encodeURLParameter(),
                    isCurrentOwner = ::stillAllowed,
                    cacheOwner = currentOwner,
                )
            }
            if (stillAllowed()) resolved else source
        }
    }

    suspend fun credits(
        source: CreditSource,
        kind: CreditKind,
        owner: MetadataAccessOwner? = captureMetadataAccessOwner(),
        missingMedia: PublicCreditMedia? = null,
        initialPage: PublicCreditPageRequest? = null,
    ): PublicCredits {
        val currentOwner = owner?.takeIf { it.isCurrent() } ?: return PublicCredits()
        if (source.wikiId == null && source.mazeId == null) return PublicCredits()
        fun stillAllowed(): Boolean = currentOwner.isCurrent() && creditAllowed(kind)
        if (!stillAllowed()) return PublicCredits()
        return withContext(Dispatchers.Default) {
            if (!stillAllowed()) return@withContext PublicCredits()
            val language = TmdbSettingsRepository.snapshot().language
            val wikiId = source.wikiId
            val effectiveMedia = initialPage?.media ?: missingMedia
            val query = wikiId?.let { creditQuery(it, kind, language, missingMedia, initialPage) }
            val person = source.mazeId?.takeIf { kind == CreditKind.PERSON && effectiveMedia != PublicCreditMedia.MOVIE && it > 0 }
            val merged = collectPublicCredits(
                personId = person,
                fromWiki = {
                    if (query == null || wikiId == null || !stillAllowed()) PublicCredits() else {
                        wiki.fetch(
                            "https://query.wikidata.org/sparql?format=json&query=" + query.encodeURLParameter(),
                            isCurrentOwner = ::stillAllowed,
                            cacheOwner = currentOwner,
                        )?.let { body ->
                            if (initialPage == null) {
                                runCatching { parseCredits(body, wikiId) }.getOrNull()
                            } else {
                                val parsed = parsePublicCreditPage(body, wikiId, initialPage)
                                parsed?.credits?.copy(wikiPage = PublicCreditPageInfo(parsed.nextCursor))
                                    // Keep valid existing partial credits if only the strict cursor
                                    // proof failed. No continuation is inferred from that response.
                                    ?: runCatching {
                                        val fallback = parseCredits(body, wikiId)
                                        fallback.copy(titles = fallback.titles.filter { item ->
                                            effectiveMedia == null || item.type == effectiveMedia.type
                                        }.take(initialPage.size))
                                    }.getOrNull()
                            }
                        } ?: PublicCredits()
                    }
                },
                fromMaze = { id, creditKind ->
                    if (!stillAllowed()) emptyList() else maze.fetch(
                        "$MazeHost/people/$id/${creditKind.path}?embed=show",
                        isCurrentOwner = ::stillAllowed,
                        cacheOwner = currentOwner,
                    )?.let { runCatching { mazeCredits(it, id) }.getOrNull() }.orEmpty()
                },
            )
            if (!stillAllowed()) return@withContext PublicCredits()
            // A new cross-provider supplement must not borrow a raw Home snapshot
            // whose historical source admission is not represented by this route.
            val decorated = if (effectiveMedia != null) merged else
                merged.withCatalog(HomeRepository.uiState.value.sections.asSequence().flatMap { it.items })
            if (stillAllowed()) decorated else PublicCredits()
        }
    }

    internal fun canLoadPublicEntityCredits(kind: CreditKind, owner: MetadataAccessOwner): Boolean =
        kind != CreditKind.PERSON && owner.isCurrent() && creditAllowed(kind)

    /**
     * One explicit bounded public-credit page. The caller owns the route and
     * request cursor; no name search, implicit owner recapture, new transport
     * or credentials, and no new raw Home enrichment for continuation pages.
     */
    suspend fun publicCreditPage(
        source: CreditSource,
        kind: CreditKind,
        owner: MetadataAccessOwner,
        request: PublicCreditPageRequest,
        isCurrentRoute: () -> Boolean = { true },
    ): PublicCreditPage? {
        val subject = source.wikiId ?: return null
        fun stillAllowed(): Boolean = owner.isCurrent() && isCurrentRoute() && creditAllowed(kind)
        if (!request.isValid() || !stillAllowed()) return null
        return withContext(Dispatchers.Default) {
            if (!stillAllowed()) return@withContext null
            val language = TmdbSettingsRepository.snapshot().language
            val query = creditQuery(subject, kind, language, page = request) ?: return@withContext null
            val body = wiki.fetch(
                "https://query.wikidata.org/sparql?format=json&query=" + query.encodeURLParameter(),
                isCurrentOwner = ::stillAllowed,
                cacheOwner = owner,
            ) ?: return@withContext null
            if (!stillAllowed()) return@withContext null
            parsePublicCreditPage(body, subject, request)?.takeIf { stillAllowed() }
        }
    }

    // One in-flight request per service. Space starts below TVmaze's 20 calls/10s and
    // back off on throttling. Cancellation includes queue time and the streamed read.
    private class Origin {
        private val lock = Mutex()
        private var lastStart: TimeSource.Monotonic.ValueTimeMark? = null
        private var intervalMs = 600L

        suspend fun fetch(
            url: String,
            locationOnly: Boolean = false,
            isCurrentOwner: () -> Boolean = { true },
            cacheOwner: MetadataAccessOwner? = null,
        ): String? = withTimeoutOrNull(5_500L) {
            if (!isCurrentOwner() || !enabled(TmdbSettingsRepository.snapshot())) return@withTimeoutOrNull null
            val profile = ProfileRepository.activeProfileId
            val scope = (if (cacheOwner == null) responses.scope(profile) else responses.scope(cacheOwner))
                ?: return@withTimeoutOrNull null
            val key = if (locationOnly) "location:$url" else url
            fun cachedResponse(): String? = if (cacheOwner == null) responses.get(scope, key)
                else cacheOwner.readIfCurrent { responses.get(scope, key) }
            cachedResponse()?.let { return@withTimeoutOrNull it.takeIf { isCurrentOwner() } }
            lock.withLock {
                // A concurrent request may have populated the cache while we waited.
                if (!isCurrentOwner() || profile != ProfileRepository.activeProfileId ||
                    !enabled(TmdbSettingsRepository.snapshot())
                ) return@withLock null
                cachedResponse()?.let { return@withLock it.takeIf { isCurrentOwner() } }
                lastStart?.let {
                    val wait = intervalMs - it.elapsedNow().inWholeMilliseconds
                    if (wait > 600L) return@withLock null
                    if (wait > 0L) delay(wait)
                }
                if (!isCurrentOwner() || profile != ProfileRepository.activeProfileId || NetworkStatusRepository.uiState.value.isOfflineLike ||
                    !enabled(TmdbSettingsRepository.snapshot())
                ) return@withLock null
                val started = TimeSource.Monotonic.markNow()
                lastStart = started
                intervalMs = 600L
                runCatchingUnlessCancelled {
                    client.prepareRequest(url) {
                        header("User-Agent", "NuvioMobileEnhanced/1.0 (https://github.com/jeff25steve/NuvioMobile-Enhanced-test)")
                        header("Accept", "application/json")
                    }.execute { response ->
                        val value = when {
                            response.status.value == 429 || response.status.value == 503 -> {
                                lastStart = TimeSource.Monotonic.markNow()
                                intervalMs = (response.headers["Retry-After"]?.toLongOrNull() ?: 60L)
                                    .coerceIn(60L, 86_400L) * 1_000L
                                null
                            }
                            !isCurrentOwner() -> null
                            locationOnly && response.status.value in 301..302 -> response.headers["Location"]
                            !locationOnly && response.status.value == 200 ->
                                readBoundedResponseBody(response.bodyAsChannel(), response.contentLength(), 2_097_152)
                            else -> null
                        } ?: return@execute null
                        if (!isCurrentOwner() || profile != ProfileRepository.activeProfileId ||
                            !enabled(TmdbSettingsRepository.snapshot())
                        ) {
                            return@execute null
                        }
                        val reusable = if (locationOnly) value.startsWith("$MazeHost/shows/") else
                            response.headers["Content-Type"]?.substringBefore(';')?.trim() == "application/json"
                        if (reusable) {
                            val ttl = reuseMillis(response.headers, GMTDate().timestamp, started.elapsedNow().inWholeMilliseconds)
                            // Cache publication is a short local transaction, not network work.
                            // The explicit route owner cannot be revoked between admission and put.
                            if (cacheOwner == null) {
                                responses.put(scope, key, value, ttl)
                            } else if (cacheOwner.readIfCurrent {
                                    responses.put(scope, key, value, ttl)
                                    true
                                } != true
                            ) return@execute null
                        }
                        value
                    }
                }.getOrNull()
            }
        }
    }

    internal fun wikiQuery(meta: MetaDetails, id: String, s: TmdbSettings): String {
        require(id.matches(Regex("tt[0-9]{7,10}")))
        val lang = s.language.substringBefore('-').lowercase().takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
        val properties = buildList {
            if (s.useProductions) add("""(wdt:P272 "studio")""")
            if (s.useNetworks) add("""(wdt:P449 "network")""")
            if (s.useCredits) add("""(wdt:P57 "director") (wdt:P58 "writer")""")
            if (meta.needsPublicLanguage(s)) add("""(wdt:P364 "language")""")
            if (meta.needsPublicCountry(s)) add("""(wdt:P495 "country")""")
        }
        val genres = meta.needsPublicGenres(s)
        val runtime = meta.needsPublicMovieRuntime(s)
        val release = meta.needsPublicMovieRelease(s)
        val branches = buildList {
            if (properties.isNotEmpty()) {
                val logos = if (s.useArtwork && (s.useProductions || s.useNetworks)) "OPTIONAL { ?entity wdt:P154 ?picture. }" else ""
                add("""{ VALUES (?prop ?kind) { ${properties.joinToString(" ")} } ?item ?prop ?entity. $logos }""")
            }
            if (s.useCredits) {
                val portraits = if (s.useArtwork) "OPTIONAL { ?entity wdt:P18 ?picture. }" else ""
                add("""{ BIND("cast" AS ?kind)
                    ?item p:P161 ?statement. ?statement wikibase:rank ?rank; ps:P161 ?entity. FILTER(?rank != wikibase:DeprecatedRank)
                    OPTIONAL { ?statement pq:P4633 ?character. } OPTIONAL { ?statement pq:P453 ?role. } $portraits
                }""")
            }
            // Add only missing basic facts to this same bounded request. Restrict
            // subqueries by the exact IMDb ID before sorting/aggregation: never
            // sweep the global graph, and reserve row capacity for old branches.
            if (genres) {
                add("""{ SELECT DISTINCT ?item ?kind ?entity WHERE {
                    ?item wdt:P345 "$id"; wdt:P136 ?entity.
                    BIND("genre" AS ?kind)
                } ORDER BY ?entity LIMIT 12 }""")
            }
            if (runtime) {
                add("""{ SELECT DISTINCT ?item ?kind ?runtimeAmount ?runtimeUnit WHERE {
                    ?item wdt:P345 "$id"; p:P2047 ?statement.
                    ?statement a wikibase:BestRank; psv:P2047 ?value.
                    ?value wikibase:quantityAmount ?runtimeAmount; wikibase:quantityUnit ?runtimeUnit.
                    FILTER NOT EXISTS {
                        ?item p:P2047 ?otherStatement.
                        ?otherStatement a wikibase:BestRank; psv:P2047 ?otherValue.
                        ?otherValue wikibase:quantityAmount ?otherAmount; wikibase:quantityUnit ?otherUnit.
                        FILTER(?runtimeAmount != ?otherAmount || ?runtimeUnit != ?otherUnit)
                    }
                    BIND("runtime" AS ?kind)
                } LIMIT 1 }""")
            }
            if (release) {
                add("""{ SELECT ?item ?kind (MIN(?year) AS ?releaseYear) WHERE {
                    ?item wdt:P345 "$id"; p:P577 ?statement.
                    ?statement a wikibase:BestRank; psv:P577 ?date.
                    ?date wikibase:timeValue ?releaseDate; wikibase:timePrecision ?datePrecision.
                    FILTER(?datePrecision IN (9,10,11))
                    BIND(YEAR(?releaseDate) AS ?year)
                    FILTER(?year >= 1000 && ?year <= 9999)
                    BIND("titleRelease" AS ?kind)
                } GROUP BY ?item ?kind }""")
            }
            // Only film series and trilogies, never awards or critics' lists.
            if (s.useCollections && meta.type == "movie" && meta.collectionItems.isEmpty()) {
                add("""{ BIND("film" AS ?kind)
                    ?item wdt:P179 ?series. VALUES ?st { wd:Q24856 wd:Q13593818 } ?series wdt:P31 ?st.
                    ?entity wdt:P179 ?series; wdt:P345 ?code; p:P577 ?published; wdt:P31 wd:Q11424.
                    ?published wikibase:rank ?rank; psv:P577 ?time. FILTER(?rank != wikibase:DeprecatedRank)
                    ?time wikibase:timePrecision ?precision; wikibase:timeValue ?release.
                    FILTER(?precision IN (9,10,11))
                }""")
            }
        }
        require(branches.isNotEmpty())
        val limit = 250 + (if (genres) 12 else 0) + (if (runtime) 1 else 0) + (if (release) 1 else 0)
        return """
            SELECT DISTINCT ?picture ?roleLabel ?item ?kind ?entity ?entityLabel ?character ?code ?release ?precision ?series ?seriesLabel
                ?runtimeAmount ?runtimeUnit ?releaseYear WHERE {
              ?item wdt:P345 "$id".
              FILTER NOT EXISTS { ?otherItem wdt:P345 "$id". FILTER(?otherItem != ?item) }
              ${branches.joinToString(" UNION ")}
              SERVICE wikibase:label { bd:serviceParam wikibase:language "$lang,en,mul". }
            } LIMIT $limit
        """.trimIndent()
    }
}

