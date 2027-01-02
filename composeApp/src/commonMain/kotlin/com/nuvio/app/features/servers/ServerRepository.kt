package com.nuvio.app.features.servers

import co.touchlab.kermit.Logger
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import kotlin.random.Random

internal fun profileScopedDeviceId(clientId: String, profileId: Int): String =
    if (profileId == 1) clientId else "$clientId-p$profileId"

data class ServersUiState(
    val connections: List<ServerConnection> = emptyList(),
    val failures: Map<String, ServerFailure> = emptyMap(),
    val revision: Int = 0,
) {
    val enabledConnections: List<ServerConnection>
        get() = connections.filter { it.enabled }
}

object ServerRepository {
    private val log = Logger.withTag("ServerRepository")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(ServersUiState())
    val uiState: StateFlow<ServersUiState> = _uiState.asStateFlow()

    private val lock = SynchronizedObject()

    @Volatile
    private var loadedProfileId: Int? = null

    @Volatile
    private var generation = 0L
    private val tokens = mutableMapOf<String, String>()
    // Installed credential lifetime, not a mutable list revision or a reusable ID.
    private val playbackOwners = mutableMapOf<String, ServerPlaybackOwner>()
    private var playbackProfileEpoch = Any()
    private var syncState = ServerSyncState()
    private var localVersion = 0L
    private val renewals = mutableMapOf<String, Mutex>()
    private val _localChanges = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val localChanges: SharedFlow<Int> = _localChanges.asSharedFlow()

    fun ensureLoaded(): Unit = synchronized(lock) {
        val profileId = ProfileRepository.activeProfileId
        if (loadedProfileId != profileId) load(profileId)
    }

    fun onProfileChanged() {
        load(ProfileRepository.activeProfileId)
    }

    /** Stable server identity per profile; the primary profile keeps the installation ID. */
    internal fun profileDeviceId(clientId: String): String =
        profileScopedDeviceId(clientId, loadedProfileId ?: ProfileRepository.activeProfileId)

    fun clearLocalState(): Unit = synchronized(lock) {
        generation++
        tokens.clear()
        playbackOwners.clear()
        playbackProfileEpoch = Any()
        loadedProfileId = null
        syncState = ServerSyncState()
        runCatching { ServerStorage.clear() }.onFailure { log.w(it) { "Unable to clear server storage" } }
        _uiState.value = ServersUiState(revision = _uiState.value.revision + 1)
        ServerMatcher.shared.clear()
    }

    fun removeProfile(profileId: Int): Unit = synchronized(lock) {
        readConnections(profileId).forEach { deleteCredential(it.credentialRef) }
        runCatching { ServerStorage.write(connectionsKey(profileId), null) }
        runCatching { ServerStorage.write(syncKey(profileId), null) }
        if (loadedProfileId == profileId) {
            playbackProfileEpoch = Any()
            load(profileId)
        }
    }

    fun connection(connectionId: String): ServerConnection? {
        ensureLoaded()
        return _uiState.value.connections.firstOrNull { it.id == connectionId }
    }

    fun enabledConnections(): List<ServerConnection> {
        ensureLoaded()
        return _uiState.value.enabledConnections
    }

    fun provider(connection: ServerConnection): ServerProvider? = ServerProviders.forId(connection.providerId)

    fun sourceLabel(connection: ServerConnection): String =
        "${provider(connection)?.displayName ?: connection.providerId} · ${connection.name}"

    fun session(connectionId: String): ServerSession? = synchronized(lock) {
        ensureLoaded()
        sessionLocked(connectionId)
    }

    private fun sessionLocked(connectionId: String): ServerSession? {
        if (loadedProfileId != ProfileRepository.activeProfileId) return null
        val connection = _uiState.value.connections.firstOrNull { it.id == connectionId && it.enabled }
            ?: return null
        val token = tokens.getOrPut(connection.credentialRef) {
            readCredential(connection.credentialRef) ?: return null
        }
        return ServerSession(
            connection, token,
            playbackOwners.getOrPut(connection.credentialRef) { ServerPlaybackOwner(playbackProfileEpoch) },
        )
    }

    private fun ServerConnection.samePlaybackAuthority(other: ServerConnection): Boolean =
        id == other.id && providerId == other.providerId && address == other.address &&
            remoteServerId == other.remoteServerId && remoteUserId == other.remoteUserId &&
            credentialRef == other.credentialRef && enabled && other.enabled

    internal fun currentPlaybackSession(started: ServerSession, startedProvider: ServerProvider): ServerSession? =
        withCurrentPlaybackSession(started, startedProvider) { it }

    // Only synchronous admission/publication work may run here. In particular, never
    // invoke provider I/O or suspend while holding this repository lock.
    internal fun <T> withCurrentPlaybackSession(
        started: ServerSession,
        startedProvider: ServerProvider,
        block: (ServerSession) -> T,
    ): T? = synchronized(lock) {
        ensureLoaded()
        val latest = sessionLocked(started.connection.id)?.takeIf {
            started.playbackOwner != null && it.playbackOwner === started.playbackOwner &&
                started.connection.samePlaybackAuthority(it.connection) && provider(it.connection) === startedProvider
        } ?: return@synchronized null
        block(latest)
    }

    private fun mayRetirePlayback(started: ServerSession): Boolean = synchronized(lock) {
        ensureLoaded()
        // A removed connection may still have resources to release; an account/profile
        // change is a different authority and must not trigger new traffic for the old owner.
        loadedProfileId == ProfileRepository.activeProfileId &&
            started.playbackOwner?.profileEpoch === playbackProfileEpoch
    }

    suspend fun <T> call(
        connectionId: String,
        block: suspend (ServerProvider, ServerSession) -> T,
    ): T {
        val (startedGeneration, session, provider) = synchronized(lock) {
            ensureLoaded()
            val connection = _uiState.value.connections.firstOrNull { it.id == connectionId }
                ?: throw ServerException(ServerFailure.NOT_FOUND)
            if (!connection.enabled) throw ServerException(ServerFailure.UNREACHABLE)
            val session = sessionLocked(connectionId) ?: throw ServerException(ServerFailure.AUTH_REQUIRED)
            val provider = provider(session.connection) ?: throw ServerException(ServerFailure.UNSUPPORTED)
            Triple(generation, session, provider)
        }
        return try {
            if (startedGeneration != generation || currentPlaybackSession(session, provider) == null) {
                throw CancellationException("Server scope changed")
            }
            val current = if (provider.renewalDue(session)) renewedAhead(provider, session) else session
            if (startedGeneration != generation || currentPlaybackSession(session, provider) == null) {
                throw CancellationException("Server scope changed")
            }
            try {
                block(provider, current)
            } catch (error: ServerException) {
                if (error.failure != ServerFailure.AUTH_REQUIRED) throw error
                val renewed = renewed(provider, current, error) ?: throw error
                if (startedGeneration != generation || currentPlaybackSession(session, provider) == null) {
                    throw CancellationException("Server scope changed")
                }
                block(provider, renewed)
            }.also {
                if (startedGeneration != generation || currentPlaybackSession(session, provider) == null) {
                    throw CancellationException("Server scope changed")
                }
                setFailure(connectionId, null)
            }
        } catch (error: ServerException) {
            if (startedGeneration == generation &&
                (error.failure == ServerFailure.AUTH_REQUIRED || error.failure == ServerFailure.UNREACHABLE)
            ) {
                setFailure(connectionId, error.failure)
            }
            throw error
        }
    }

    /**
     * Do not turn a delayed play report into an operation on a replacement registration.
     * Terminal cleanup may use its own original session, without renewing retired credentials.
     */
    internal suspend fun <T> callForPlayback(
        started: ServerSession,
        startedProvider: ServerProvider,
        terminal: Boolean = false,
        block: suspend (ServerProvider, ServerSession) -> T,
    ): T? {
        val session = currentPlaybackSession(started, startedProvider)
            ?: return if (terminal && mayRetirePlayback(started)) block(startedProvider, started) else null
        val current = if (startedProvider.renewalDue(session)) {
            try {
                renewed(startedProvider, session, failure = null) ?: session
            } catch (error: ServerException) {
                if (error.failure == ServerFailure.AUTH_REQUIRED) throw error
                session
            }
        } else session
        if (currentPlaybackSession(started, startedProvider) == null) {
            return if (terminal && mayRetirePlayback(started)) block(startedProvider, started) else null
        }
        return try {
            block(startedProvider, current)
        } catch (error: ServerException) {
            if (error.failure != ServerFailure.AUTH_REQUIRED) throw error
            if (currentPlaybackSession(started, startedProvider) == null) throw error
            val renewed = renewed(startedProvider, current, error) ?: throw error
            if (currentPlaybackSession(started, startedProvider) == null) throw error
            block(startedProvider, renewed)
        }
    }

    /** Renews ahead of time; the current token is kept when the server can't be asked right now. */
    private suspend fun renewedAhead(provider: ServerProvider, session: ServerSession): ServerSession = try {
        renewed(provider, session, failure = null) ?: session
    } catch (error: ServerException) {
        if (error.failure == ServerFailure.AUTH_REQUIRED) throw error
        session
    }

    /** One renewal at a time per connection: a call that waited gets the token the first one saved. */
    private suspend fun renewed(
        provider: ServerProvider,
        session: ServerSession,
        failure: ServerException?,
    ): ServerSession? {
        val startedGeneration = generation
        val connectionId = session.connection.id
        val mutex = synchronized(lock) { renewals.getOrPut(connectionId) { Mutex() } }
        return mutex.withLock {
            val latest = currentPlaybackSession(session, provider)
            if (latest == null || startedGeneration != generation) return@withLock null
            if (latest.token != session.token) return@withLock latest
            val profileId = loadedProfileId ?: return@withLock null
            val token = provider.renewToken(latest, failure) ?: return@withLock null
            if (!replaceToken(
                    profileId, latest.connection, latest.token, token,
                    latest.playbackOwner,
                    startedGeneration,
                    provider,
                )
            ) return@withLock null
            ServerSession(latest.connection, token, latest.playbackOwner)
        }
    }

    /** Saves [token] only while [profileId] is loaded and the connection still holds [previous]. */
    private fun replaceToken(
        profileId: Int,
        connection: ServerConnection,
        previous: String,
        token: String,
        owner: ServerPlaybackOwner?,
        expectedGeneration: Long,
        expectedProvider: ServerProvider,
    ): Boolean = synchronized(lock) {
        val current = tokens[connection.credentialRef] ?: readCredential(connection.credentialRef)
        if (loadedProfileId != profileId || ProfileRepository.activeProfileId != profileId || current != previous) {
            return@synchronized false
        }
        if (expectedGeneration != generation || owner == null ||
            playbackOwners[connection.credentialRef] !== owner ||
            _uiState.value.connections.none { it.samePlaybackAuthority(connection) } ||
            provider(connection) !== expectedProvider
        ) return@synchronized false
        val saved = runCatching { ServerStorage.write(credentialKey(connection.credentialRef), token) }.isSuccess
            .also { if (it) tokens[connection.credentialRef] = token }
        if (!saved) return@synchronized false
        if (provider(connection)?.renewalChangesAccount(previous, token) != false) {
            syncState = syncState.copy(pendingPush = true)
            localVersion++
            persistSyncState()
            _localChanges.tryEmit(profileId)
        }
        true
    }

    suspend fun connect(provider: ServerProvider, address: String, username: String, password: String): ServerConnection =
        connect(provider) { provider.signIn(address, username, password) }

    suspend fun connect(provider: ServerProvider, signIn: suspend () -> ServerSignIn): ServerConnection {
        ensureLoaded()
        val startedGeneration = generation
        val profileId = loadedProfileId ?: ProfileRepository.activeProfileId
        val signIn = signIn()
        val existing = _uiState.value.connections.firstOrNull {
            it.providerId == provider.id &&
                it.remoteServerId == signIn.serverId &&
                it.remoteUserId == signIn.userId
        }
        val draft = ServerConnection(
            id = existing?.id ?: newId("c"),
            providerId = provider.id,
            name = signIn.serverName,
            address = signIn.address,
            remoteServerId = signIn.serverId,
            remoteUserId = signIn.userId,
            userName = signIn.userName,
            credentialRef = newId("k"),
            libraries = existing?.libraries.orEmpty(),
            enabled = true,
            useCatalogMetadata = existing?.useCatalogMetadata ?: false,
            importWatchState = existing?.importWatchState ?: false,
        )
        val libraries = provider.libraries(ServerSession(draft, signIn.token))
        return synchronized(lock) {
            if (startedGeneration != generation || profileId != loadedProfileId ||
                profileId != ProfileRepository.activeProfileId
            ) throw CancellationException("Server scope changed")
            val connection = draft.copy(libraries = mergeLibraries(existing?.libraries.orEmpty(), libraries))
            storeLoaded(connection, signIn.token)
            existing?.let { deleteCredential(it.credentialRef) }
            connection
        }
    }

    internal fun store(connection: ServerConnection, token: String): Unit = synchronized(lock) {
        ensureLoaded()
        storeLoaded(connection, token)
    }

    private fun storeLoaded(connection: ServerConnection, token: String) {
        writeCredential(connection.credentialRef, token)
        saveConnections(
            _uiState.value.connections.filterNot { it.id == connection.id } + connection,
            invalidate = true,
        )
        setFailure(connection.id, null)
    }

    suspend fun refreshLibraries(connectionId: String) {
        val libraries = call(connectionId) { provider, session -> provider.libraries(session) }
        updateConnection(connectionId) { it.copy(libraries = mergeLibraries(it.libraries, libraries)) }
    }

    fun setLibrarySelected(connectionId: String, libraryId: String, selected: Boolean) {
        updateConnection(connectionId) { connection ->
            connection.copy(
                libraries = connection.libraries.map {
                    if (it.id == libraryId) it.copy(selected = selected) else it
                },
            )
        }
    }

    fun setCatalogMetadata(connectionId: String, enabled: Boolean) {
        updateConnection(connectionId) { it.copy(useCatalogMetadata = enabled) }
    }

    fun setImportWatchState(connectionId: String, enabled: Boolean) {
        updateConnection(connectionId) { it.copy(importWatchState = enabled) }
    }

    fun setEnabled(connectionId: String, enabled: Boolean) {
        updateConnection(connectionId) { it.copy(enabled = enabled) }
    }

    fun remove(connectionId: String): Unit = synchronized(lock) {
        ensureLoaded()
        val connection = _uiState.value.connections.firstOrNull { it.id == connectionId } ?: return@synchronized
        val session = sessionLocked(connectionId)
        val provider = provider(connection)
        saveConnections(_uiState.value.connections.filterNot { it.id == connectionId }, invalidate = true)
        deleteCredential(connection.credentialRef)
        setFailure(connectionId, null)
        if (session != null && provider != null) {
            scope.launch {
                withContext(NonCancellable) {
                    withTimeoutOrNull(5_000L) {
                        if (mayRetirePlayback(session)) runCatching { provider.signOut(session) }
                    }
                }
            }
        }
    }

    fun syncSnapshot(profileId: Int): ServerSyncSnapshot? {
        ensureLoaded()
        if (loadedProfileId != profileId) return null
        return ServerSyncSnapshot(
            profileId = profileId,
            version = localVersion,
            servers = _uiState.value.connections.mapNotNull { connection ->
                token(connection.credentialRef)
                    ?.let { token -> provider(connection)?.tokenForAccount(token) ?: token }
                    ?.takeIf { it.length <= MAX_ACCOUNT_TOKEN_LENGTH }
                    ?.let(connection::toSynced)
            },
            pendingPush = syncState.pendingPush,
            syncedKeys = syncState.syncedKeys?.toSet(),
        )
    }

    fun applySync(snapshot: ServerSyncSnapshot, servers: List<SyncedServer>, keys: Set<String>): Boolean = synchronized(lock) {
        if (loadedProfileId != snapshot.profileId || localVersion != snapshot.version) return@synchronized false
        val current = _uiState.value.connections
        val currentByKey = current.associateBy { serverKey(it.providerId, it.remoteServerId, it.remoteUserId) }
        val usedIds = mutableSetOf<String>()
        var changed = false
        val merged = servers.map { server ->
            val local = currentByKey[server.key]
            val credentialRef = local?.credentialRef ?: newId("k")
            val id = local?.id ?: server.id.takeUnless { id -> current.any { it.id == id } || id in usedIds } ?: newId("c")
            usedIds += id
            val localToken = local?.let { token(credentialRef) }
            val chosen = localToken?.takeIf { provider(local)?.keepsLocalToken(it, server.token) == true } ?: server.token
            if (token(credentialRef) != chosen) {
                writeCredential(credentialRef, chosen)
                local?.let { setFailure(it.id, null) }
                changed = true
            }
            server.toConnection(id, credentialRef)
        }
        val offered = snapshot.servers.mapTo(mutableSetOf()) { it.key }
        val deviceOnly = current.filter {
            it.id !in usedIds && serverKey(it.providerId, it.remoteServerId, it.remoteUserId) !in offered
        }
        usedIds += deviceOnly.map { it.id }
        val connections = merged + deviceOnly
        current.filter { it.id !in usedIds }.forEach { removed ->
            deleteCredential(removed.credentialRef)
            setFailure(removed.id, null)
        }
        syncState = ServerSyncState(pendingPush = false, syncedKeys = keys.toList())
        if (changed || connections != current) saveConnections(connections, invalidate = true, local = false)
        persistSyncState()
        true
    }

    fun markPushed(snapshot: ServerSyncSnapshot) {
        if (loadedProfileId != snapshot.profileId) return
        syncState = ServerSyncState(
            pendingPush = syncState.pendingPush && localVersion != snapshot.version,
            syncedKeys = snapshot.servers.map { it.key },
        )
        persistSyncState()
    }

    private fun load(profileId: Int): Unit = synchronized(lock) {
        generation++
        tokens.clear()
        playbackOwners.clear()
        if (loadedProfileId != profileId) playbackProfileEpoch = Any()
        loadedProfileId = profileId
        syncState = readSyncState(profileId)
        ServerMatcher.shared.clear()
        _uiState.value = ServersUiState(
            connections = readConnections(profileId),
            revision = _uiState.value.revision + 1,
        )
    }

    private fun updateConnection(connectionId: String, transform: (ServerConnection) -> ServerConnection): Unit = synchronized(lock) {
        ensureLoaded()
        val connections = _uiState.value.connections.map { if (it.id == connectionId) transform(it) else it }
        saveConnections(connections, invalidate = true)
    }

    private fun saveConnections(connections: List<ServerConnection>, invalidate: Boolean, local: Boolean = true): Unit = synchronized(lock) {
        val profileId = loadedProfileId ?: return@synchronized
        if (local) {
            syncState = syncState.copy(pendingPush = true)
            localVersion++
            persistSyncState()
        }
        runCatching {
            ServerStorage.write(
                connectionsKey(profileId),
                json.encodeToString(ListSerializer(ServerConnection.serializer()), connections),
            )
        }.onFailure { log.w(it) { "Unable to save server connections" } }
        if (invalidate) {
            generation++
            val replacements = connections.associateBy { it.id }
            _uiState.value.connections.forEach { old ->
                if (replacements[old.id]?.samePlaybackAuthority(old) != true) {
                    playbackOwners.remove(old.credentialRef)
                }
            }
        }
        _uiState.update { it.copy(connections = connections, revision = it.revision + 1) }
        if (local) _localChanges.tryEmit(profileId)
    }

    private fun persistSyncState() {
        val profileId = loadedProfileId ?: return
        runCatching {
            ServerStorage.write(syncKey(profileId), json.encodeToString(ServerSyncState.serializer(), syncState))
        }.onFailure { log.w(it) { "Unable to save server sync state" } }
    }

    private fun readSyncState(profileId: Int): ServerSyncState =
        runCatching {
            ServerStorage.read(syncKey(profileId))?.let { json.decodeFromString(ServerSyncState.serializer(), it) }
        }.getOrNull() ?: ServerSyncState()

    private fun token(ref: String): String? = synchronized(lock) {
        tokens[ref] ?: readCredential(ref)?.also { tokens[ref] = it }
    }

    private fun setFailure(connectionId: String, failure: ServerFailure?) {
        _uiState.update { state ->
            if (state.failures[connectionId] == failure) return@update state
            val failures = if (failure == null) state.failures - connectionId else state.failures + (connectionId to failure)
            state.copy(failures = failures)
        }
    }

    private fun readConnections(profileId: Int): List<ServerConnection> =
        runCatching {
            ServerStorage.read(connectionsKey(profileId))
                ?.let { json.decodeFromString(ListSerializer(ServerConnection.serializer()), it) }
        }.getOrNull().orEmpty()

    private fun readCredential(ref: String): String? =
        runCatching { ServerStorage.read(credentialKey(ref)) }.getOrNull()

    private fun writeCredential(ref: String, token: String) = synchronized(lock) {
        ServerStorage.write(credentialKey(ref), token)
        tokens[ref] = token
        playbackOwners.remove(ref)
    }

    private fun deleteCredential(ref: String): Unit = synchronized(lock) {
        tokens.remove(ref)
        playbackOwners.remove(ref)
        runCatching { ServerStorage.write(credentialKey(ref), null) }
    }

    private fun mergeLibraries(previous: List<ServerLibrary>, current: List<ServerLibrary>): List<ServerLibrary> {
        val selection = previous.associate { it.id to it.selected }
        return current.map { library -> library.copy(selected = selection[library.id] ?: true) }
    }

    private const val MAX_ACCOUNT_TOKEN_LENGTH = 1024

    private fun connectionsKey(profileId: Int) = "profile.$profileId.connections"

    private fun syncKey(profileId: Int) = "profile.$profileId.sync"

    private fun credentialKey(ref: String) = "credential.$ref"

    private fun newId(prefix: String): String =
        prefix + (0 until 15).joinToString("") { Random.nextInt(16).toString(16) }
}
