package com.nuvio.app.features.debrid

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamClientResolve
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.epochMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.debrid_missing_api_key
import nuvio.composeapp.generated.resources.debrid_not_cached
import nuvio.composeapp.generated.resources.debrid_resolve_failed
import nuvio.composeapp.generated.resources.debrid_stream_stale
import org.jetbrains.compose.resources.getString

object DirectDebridPlaybackResolver {
    private val localAddonStreamResolver = LocalDebridAddonStreamResolver()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val resolveCache = OwnerScopedDebridResolveCache<DebridServiceCredential, DebridResolveRequestKey>(scope, ::epochMs)
    private val ownerObservation by lazy {
        scope.launch(start = CoroutineStart.LAZY) {
            resolverOwnershipChanges().collect { resolveCache.invalidateIfDetached() }
        }
    }

    /** [forceRefresh] drops the in-memory resolved link first, so a new one is requested from the provider. */
    suspend fun resolve(
        stream: StreamItem,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean = false,
    ): DirectDebridResolveResult {
        if (!shouldResolveToPlayableStream(stream)) return DirectDebridResolveResult.Stale
        val grant = captureResolverGrant() ?: return DirectDebridResolveResult.Stale
        val result = resolveWithGrant(grant, stream, season, episode, forceRefresh)
        return grant.readIfCurrent { result } ?: DirectDebridResolveResult.Stale
    }

    private suspend fun resolveWithGrant(
        grant: DebridResolverGrant<DebridServiceCredential>,
        stream: StreamItem,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean,
    ): DirectDebridResolveResult {
        if (!shouldResolveToPlayableStream(stream, grant.credential)) return DirectDebridResolveResult.Stale
        val cacheKey = stream.debridResolveCacheKey(season, episode)
        if (cacheKey == null) {
            return grant.runWhileCurrent { credential -> resolveUncached(stream, season, episode, credential) }
                ?: DirectDebridResolveResult.Stale
        }
        ownerObservation.start()
        return resolveCache.resolve(grant, cacheKey, forceRefresh) { credential ->
            resolveUncached(stream, season, episode, credential)
        }
    }

    suspend fun cachedPlayableStream(stream: StreamItem, season: Int?, episode: Int?): StreamItem? {
        if (!shouldResolveToPlayableStream(stream)) return null
        val grant = captureResolverGrant() ?: return null
        if (!shouldResolveToPlayableStream(stream, grant.credential)) return null
        val cacheKey = stream.debridResolveCacheKey(season, episode) ?: return null
        ownerObservation.start()
        val result = resolveCache.cached(grant, cacheKey) ?: return null
        return grant.readIfCurrent { stream.withResolvedDebridUrl(result) }
    }

    fun shouldResolveToPlayableStream(stream: StreamItem): Boolean {
        val settings = DebridSettingsRepository.snapshot()
        val credential = settings.activeResolverCredential.takeIf { settings.canResolvePlayableLinks } ?: return false
        return shouldResolveToPlayableStream(stream, credential)
    }

    private fun shouldResolveToPlayableStream(stream: StreamItem, credential: DebridServiceCredential): Boolean {
        if (stream.needsLocalDebridResolve) {
            return stream.isInstalledAddonStream &&
                credential.provider.supports(DebridProviderCapability.LocalTorrentResolve)
        }
        if (!stream.isInstalledAddonStream || !stream.isDirectDebridStream || stream.playableDirectUrl != null) {
            return false
        }
        val providerId = DebridProviders.byId(stream.clientResolve?.service)?.id ?: return false
        return providerId == credential.provider.id &&
            credential.apiKey.isNotBlank() &&
            DebridProviderApis.apiFor(providerId) != null
    }

    /** Always use the immutable credential captured by the original owner lease. */
    private suspend fun resolveUncached(
        stream: StreamItem,
        season: Int?,
        episode: Int?,
        credential: DebridServiceCredential,
    ): DirectDebridResolveResult {
        currentCoroutineContext().ensureActive()
        if (stream.needsLocalDebridResolve) {
            return localAddonStreamResolver.resolve(stream, season, episode, credential)
        }
        val providerId = DebridProviders.byId(stream.clientResolve?.service)?.id
            ?: return DirectDebridResolveResult.Error
        if (providerId != credential.provider.id) return DirectDebridResolveResult.Stale
        val apiKey = credential.apiKey.trim().takeIf { it.isNotBlank() }
            ?: return DirectDebridResolveResult.MissingApiKey
        val api = DebridProviderApis.apiFor(providerId) ?: return DirectDebridResolveResult.Error
        return api.resolveClientStream(stream, apiKey, season, episode)
    }

    suspend fun resolveToPlayableStream(
        stream: StreamItem,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean = false,
    ): DirectDebridPlayableResult {
        if (!shouldResolveToPlayableStream(stream)) {
            return DirectDebridPlayableResult.Success(stream)
        }
        val grant = captureResolverGrant() ?: return DirectDebridPlayableResult.Stale
        val result = resolveWithGrant(grant, stream, season, episode, forceRefresh)
        return grant.readIfCurrent {
            when (result) {
                is DirectDebridResolveResult.Success -> DirectDebridPlayableResult.Success(stream.withResolvedDebridUrl(result))
                DirectDebridResolveResult.MissingApiKey -> DirectDebridPlayableResult.MissingApiKey
                DirectDebridResolveResult.NotCached -> DirectDebridPlayableResult.NotCached
                DirectDebridResolveResult.Stale -> DirectDebridPlayableResult.Stale
                DirectDebridResolveResult.Error -> DirectDebridPlayableResult.Error
            }
        } ?: DirectDebridPlayableResult.Stale
    }
}

/** Value identity for repeated captures of one owner; no raw credential or legacy key hash. */
private data class DebridResolverOwnerKey(
    val profile: ProfileSettingsOwner,
    val auth: Any,
    val cachedAssociation: CachedProfileAssociation?,
    val resolverToken: Any,
) {
    override fun toString(): String = "DebridResolverOwnerKey"
}

private fun resolverOwnershipChanges(): Flow<Unit> = combine(
    AuthRepository.openSessionOwnershipChanges,
    ProfileRepository.profileSettingsRevocations,
    DebridSettingsRepository.resolverCredentialChanges,
) { _, _, _ -> Unit }.flowOn(Dispatchers.Default)

private fun captureResolverGrant(): DebridResolverGrant<DebridServiceCredential>? {
    val profile = ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId) ?: return null
    var cachedAssociation: CachedProfileAssociation? = null
    val auth = AuthRepository.captureLocalProfileSessionLease {
        ProfileRepository.captureCachedProfileAssociation(profile).also { cachedAssociation = it }?.accountId
    } ?: return null
    val association = cachedAssociation

    fun <T> readOwner(action: () -> T): T? {
        var result: T? = null
        AuthRepository.runIfLocalProfileSessionLeaseCurrent(auth) {
            ProfileRepository.runIfCurrentSettingsOwner(profile) {
                val associationCurrent = auth !is AuthRepository.LocalProfileSessionLease.Cached ||
                    (association != null && ProfileRepository.captureCachedProfileAssociation(profile) == association)
                if (associationCurrent) result = action()
            }
        }
        return result
    }

    val snapshot = readOwner {
        DebridSettingsRepository.resolverCredentialSnapshotForProfile(profile.profileId)
    } ?: return null
    val authKey = when (auth) {
        is AuthRepository.LocalProfileSessionLease.Live -> auth.lease.identity to auth.lease.resetRevision
        is AuthRepository.LocalProfileSessionLease.Cached -> auth.identity to auth.stamp
    }
    val grant = DebridResolverGrant(
        DebridResolverOwnerKey(profile, authKey, association, snapshot.token),
        snapshot.credential,
        resolverOwnershipChanges(),
    ) { action ->
        readOwner {
            DebridSettingsRepository.withCurrentResolverCredential(profile.profileId, snapshot.token) {
                action()
                true
            }
        } == true
    }
    return grant.takeIf { it.isCurrent() }
}

sealed class DirectDebridPlayableResult {
    data class Success(val stream: StreamItem) : DirectDebridPlayableResult()
    data object MissingApiKey : DirectDebridPlayableResult()
    data object NotCached : DirectDebridPlayableResult()
    data object Stale : DirectDebridPlayableResult()
    data object Error : DirectDebridPlayableResult()
}

sealed class DirectDebridResolveResult {
    data class Success(
        val url: String,
        val filename: String?,
        val videoSize: Long?,
    ) : DirectDebridResolveResult()

    data object MissingApiKey : DirectDebridResolveResult()
    data object NotCached : DirectDebridResolveResult()
    data object Stale : DirectDebridResolveResult()
    data object Error : DirectDebridResolveResult()
}

fun DirectDebridPlayableResult.toastMessage(): String? =
    when (this) {
        is DirectDebridPlayableResult.Success -> null
        DirectDebridPlayableResult.MissingApiKey -> runBlocking { getString(Res.string.debrid_missing_api_key) }
        DirectDebridPlayableResult.NotCached -> runBlocking { getString(Res.string.debrid_not_cached) }
        DirectDebridPlayableResult.Stale -> runBlocking { getString(Res.string.debrid_stream_stale) }
        DirectDebridPlayableResult.Error -> runBlocking { getString(Res.string.debrid_resolve_failed) }
    }

private class LocalDebridAddonStreamResolver(
    private val fileSelector: TorboxFileSelector = TorboxFileSelector(),
    private val premiumizeFileSelector: PremiumizeDirectDownloadFileSelector = PremiumizeDirectDownloadFileSelector(),
) {
    suspend fun resolve(
        stream: StreamItem,
        season: Int?,
        episode: Int?,
        account: DebridServiceCredential,
    ): DirectDebridResolveResult {
        val apiKey = account.apiKey.trim()

        val hash = stream.infoHash?.trim()?.lowercase()
        if (stream.debridCacheStatus?.state == StreamDebridCacheState.NOT_CACHED) {
            return DirectDebridResolveResult.NotCached
        }
        if (
            !hash.isNullOrBlank() &&
            stream.debridCacheStatus?.state != StreamDebridCacheState.CACHED &&
            account.provider.supports(DebridProviderCapability.LocalTorrentCacheCheck)
        ) {
            when (LocalDebridService.isCached(account, hash)) {
                false -> return DirectDebridResolveResult.NotCached
                true, null -> Unit
            }
        }

        currentCoroutineContext().ensureActive()
        val magnet = DebridMagnetBuilder.fromStream(stream)
            ?: return DirectDebridResolveResult.Stale
        val resolve = stream.toResolveMetadata(season, episode, account.provider.id)

        return when (account.provider.id) {
            DebridProviders.TORBOX_ID -> resolveTorbox(stream, resolve, apiKey, magnet, season, episode)
            DebridProviders.PREMIUMIZE_ID -> resolvePremiumizeDirectDownload(
                apiKey = apiKey,
                source = magnet,
                resolve = resolve,
                season = season,
                episode = episode,
                fallbackFilename = stream.behaviorHints.filename,
                fallbackSize = stream.behaviorHints.videoSize,
                fileSelector = premiumizeFileSelector,
            )
            else -> DirectDebridResolveResult.Error
        }
    }

    private suspend fun resolveTorbox(
        stream: StreamItem,
        resolve: StreamClientResolve,
        apiKey: String,
        magnet: String,
        season: Int?,
        episode: Int?,
    ): DirectDebridResolveResult {
        return try {
            val create = TorboxApiClient.createTorrent(apiKey = apiKey, magnet = magnet)
            currentCoroutineContext().ensureActive()
            val torrentId = create.body?.takeIf { it.success != false }?.data?.resolvedTorrentId()
                ?: return create.toFailureForCreate()

            val torrent = TorboxApiClient.getTorrent(apiKey = apiKey, id = torrentId)
            currentCoroutineContext().ensureActive()
            if (!torrent.isSuccessful) {
                return DirectDebridResolveResult.Stale
            }
            val files = torrent.body?.data?.files.orEmpty()
            val file = fileSelector.selectFile(files, resolve, season, episode)
                ?: return DirectDebridResolveResult.Stale
            val fileId = file.id ?: return DirectDebridResolveResult.Stale

            val link = TorboxApiClient.requestDownloadLink(
                apiKey = apiKey,
                torrentId = torrentId,
                fileId = fileId,
            )
            currentCoroutineContext().ensureActive()
            if (!link.isSuccessful) {
                return DirectDebridResolveResult.Stale
            }
            val url = link.body?.data?.takeIf { it.isNotBlank() }
                ?: return DirectDebridResolveResult.Stale

            DirectDebridResolveResult.Success(
                url = url,
                filename = file.displayName().takeIf { it.isNotBlank() }
                    ?: stream.behaviorHints.filename?.takeIf { it.isNotBlank() },
                videoSize = file.size ?: stream.behaviorHints.videoSize,
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            DirectDebridResolveResult.Error
        }
    }
}

/** Structured fields avoid delimiter collisions; the cache partition owns credential identity. */
private data class DebridResolveRequestKey(
    val localTorrent: Boolean,
    val identity: String,
    val fileIdx: Int?,
    val filename: String,
    val season: Int?,
    val episode: Int?,
) {
    override fun toString(): String = "DebridResolveRequestKey"
}

private fun StreamItem.debridResolveCacheKey(season: Int?, episode: Int?): DebridResolveRequestKey? {
    if (needsLocalDebridResolve) {
        val identity = infoHash ?: torrentMagnetUri ?: behaviorHints.filename ?: return null
        return DebridResolveRequestKey(
            true,
            identity.trim().lowercase(),
            fileIdx,
            behaviorHints.filename.orEmpty().trim().lowercase(),
            season,
            episode,
        )
    }
    val resolve = clientResolve ?: return null
    val identity = resolve.infoHash
        ?: resolve.magnetUri
        ?: resolve.torrentName
        ?: resolve.filename
        ?: return null
    return DebridResolveRequestKey(
        false,
        identity.trim().lowercase(),
        resolve.fileIdx,
        (resolve.filename ?: behaviorHints.filename).orEmpty().trim().lowercase(),
        season ?: resolve.season,
        episode ?: resolve.episode,
    )
}

private fun StreamItem.toResolveMetadata(season: Int?, episode: Int?, providerId: String): StreamClientResolve =
    StreamClientResolve(
        type = "torrent",
        infoHash = infoHash,
        fileIdx = fileIdx,
        magnetUri = torrentMagnetUri,
        sources = sources,
        filename = behaviorHints.filename,
        season = season,
        episode = episode,
        service = providerId,
        isCached = debridCacheStatus?.state == StreamDebridCacheState.CACHED,
    )

private fun DebridApiResponse<TorboxEnvelopeDto<TorboxCreateTorrentDataDto>>.toFailureForCreate(): DirectDebridResolveResult =
    when (status) {
        401, 403 -> DirectDebridResolveResult.Error
        409 -> DirectDebridResolveResult.NotCached
        else -> DirectDebridResolveResult.Stale
    }

private fun StreamItem.withResolvedDebridUrl(result: DirectDebridResolveResult.Success): StreamItem =
    copy(
        url = result.url,
        externalUrl = null,
        behaviorHints = behaviorHints.mergeResolvedDebridHints(result),
        debridResolved = true,
    )

private fun StreamBehaviorHints.mergeResolvedDebridHints(result: DirectDebridResolveResult.Success): StreamBehaviorHints =
    copy(
        filename = result.filename ?: filename,
        videoSize = result.videoSize ?: videoSize,
    )
