package com.nuvio.app.core.sync

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthSessionIdentity
import com.nuvio.app.core.auth.isAuthSessionIdentityCurrentForProfile
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettings
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.mdblist.MdbListSettings
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val PROVIDER_CREDENTIAL_PUSH_DEBOUNCE_MS = 500L

private data class ProviderCredentialBaselineScope(
    val userId: String,
    val serverConfiguration: com.nuvio.app.core.network.ServerConfiguration,
    val profileId: Int,
)

private data class ProviderCredentialScope(
    val identity: AuthSessionIdentity,
    val profileId: Int,
    val settingsOwner: ProfileSettingsOwner,
) {
    val baselineScope = ProviderCredentialBaselineScope(
        userId = identity.userId,
        serverConfiguration = identity.serverConfiguration,
        profileId = profileId,
    )
}

private data class ScopedCredentialObservation(
    val scope: ProviderCredentialScope,
    val snapshot: ProviderCredentialSnapshot,
)

object ProviderCredentialSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("ProviderCredentialSync")
    private val syncMutex = Mutex()
    private val stateLock = SynchronizedObject()
    private val observedSnapshots = mutableMapOf<ProviderCredentialBaselineScope, ProviderCredentialSnapshot>()
    private val baselineSnapshots = mutableMapOf<ProviderCredentialBaselineScope, ProviderCredentialSnapshot>()
    private var observeJob: Job? = null
    private var isApplyingRemote = false

    @OptIn(FlowPreview::class)
    fun startObserving() {
        if (observeJob?.isActive == true) return
        ensureRepositoriesLoaded()
        observeJob = scope.launch {
            observeCredentialSnapshots()
                .filterNotNull()
                .distinctUntilChanged()
                .debounce(PROVIDER_CREDENTIAL_PUSH_DEBOUNCE_MS)
                .collect(::handleLocalSnapshot)
        }
    }

    fun clearAccountState() {
        observeJob?.cancel()
        observeJob = null
        synchronized(stateLock) {
            observedSnapshots.clear()
            baselineSnapshots.clear()
        }
    }

    internal fun onProfileChanged() {
        if (observeJob?.isActive != true) return
        ensureRepositoriesLoaded()
        val profileId = ProfileRepository.activeProfileId
        val credentialScope = currentScope(profileId) ?: return
        withCurrentScope(credentialScope) {
            val snapshot = currentSnapshot(profileId)
            synchronized(stateLock) {
                observedSnapshots[credentialScope.baselineScope] = snapshot
                baselineSnapshots[credentialScope.baselineScope] = snapshot
            }
        }
    }

    suspend fun syncFromRemote(profileId: Int): Boolean = syncMutex.withLock {
        ensureRepositoriesLoaded()
        val credentialScope = currentScope(profileId) ?: return@withLock false
        try {
            if (!isCurrentScope(credentialScope)) return@withLock false
            val localSnapshot = withCurrentScope(credentialScope) { currentSnapshot(profileId) }
                ?: return@withLock false
            val rows = pullRows(profileId, credentialScope) ?: return@withLock false
            val remoteSnapshot = localSnapshot.mergeRemote(rows)
            val applied = remoteSnapshot != localSnapshot
            if (applied) {
                isApplyingRemote = true
                val committed = try {
                    applySnapshot(remoteSnapshot, credentialScope)
                } finally {
                    isApplyingRemote = false
                }
                if (!committed) return@withLock false
            }
            val baselineCommitted = withCurrentScope(credentialScope) {
                synchronized(stateLock) {
                    observedSnapshots[credentialScope.baselineScope] = remoteSnapshot
                    baselineSnapshots[credentialScope.baselineScope] = remoteSnapshot
                }
                true
            } == true
            if (!baselineCommitted) return@withLock false
            log.d { "Synchronized ${remoteSnapshot.values.size} credentials for profile $profileId applied=$applied" }
            applied
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            AuthRepository.signOutIfSessionInvalid(
                error,
                "Provider credential sync",
                credentialScope.identity,
            )
            log.e(error) { "Provider credential sync failed for profile $profileId" }
            throw error
        }
    }

    private suspend fun pushSnapshot(
        snapshot: ProviderCredentialSnapshot,
        expectedScope: ProviderCredentialScope,
    ): Boolean {
        if (!isCurrentScope(expectedScope)) return false
        SupabaseProvider.client.postgrest.rpc(
            function = "sync_push_provider_credentials",
            parameters = credentialParams(snapshot),
        )
        if (!isCurrentScope(expectedScope)) return false
        log.d { "Pushed ${snapshot.values.size} credentials for profile ${snapshot.profileId}" }
        return true
    }

    private suspend fun pullRows(
        profileId: Int,
        expectedScope: ProviderCredentialScope,
    ): List<SupabaseProviderCredential>? {
        if (!isCurrentScope(expectedScope)) return null
        val params = buildJsonObject {
            put("p_profile_id", profileId)
        }
        val rows = SupabaseProvider.client.postgrest
            .rpc("sync_pull_provider_credentials", params)
            .decodeList<SupabaseProviderCredential>()
        return rows.takeIf { isCurrentScope(expectedScope) }
    }

    private fun credentialParams(snapshot: ProviderCredentialSnapshot) = buildJsonObject {
        put("p_profile_id", snapshot.profileId)
        put("p_credentials", buildJsonArray {
            snapshot.values.forEach { credential ->
                add(buildJsonObject {
                    put("provider", credential.provider)
                    put("credential_json", credential.credentialJson())
                })
            }
        })
        putSyncOriginClientId()
    }

    private fun observeCredentialSnapshots() = combine(
        ProfileRepository.state,
        DebridSettingsRepository.uiState,
        TmdbSettingsRepository.uiState,
        MdbListSettingsRepository.uiState,
        PlayerSettingsRepository.uiState,
    ) { _, debrid, tmdb, mdbList, player ->
        val profileId = ProfileRepository.activeProfileId
        val scope = currentScope(profileId) ?: return@combine null
        ScopedCredentialObservation(scope, buildSnapshot(
            profileId = profileId,
            debrid = debrid,
            tmdb = tmdb,
            mdbList = mdbList,
            player = player,
        ))
    }

    private fun currentSnapshot(profileId: Int): ProviderCredentialSnapshot {
        check(ProfileRepository.activeProfileId == profileId)
        val snapshot = buildSnapshot(
            profileId = profileId,
            debrid = DebridSettingsRepository.snapshot(),
            tmdb = TmdbSettingsRepository.snapshot(),
            mdbList = MdbListSettingsRepository.snapshot(),
            player = PlayerSettingsRepository.uiState.value,
        )
        check(ProfileRepository.activeProfileId == profileId)
        return snapshot
    }

    internal fun buildSnapshot(
        profileId: Int,
        debrid: DebridSettings,
        tmdb: TmdbSettings,
        mdbList: MdbListSettings,
        player: PlayerSettingsUiState,
    ): ProviderCredentialSnapshot = ProviderCredentialSnapshot(
        profileId = profileId,
        values = buildList {
            DebridProviders.all().forEach { provider ->
                add(
                    ProviderCredentialValue(
                        provider = ProviderCredentialIds.debrid(provider.id),
                        field = PROVIDER_API_KEY_FIELD,
                        value = debrid.apiKeyFor(provider.id).trim(),
                    ),
                )
            }
            add(ProviderCredentialValue(ProviderCredentialIds.TMDB, PROVIDER_API_KEY_FIELD, tmdb.apiKey.trim()))
            add(ProviderCredentialValue(ProviderCredentialIds.MDBLIST, PROVIDER_API_KEY_FIELD, mdbList.apiKey.trim()))
            add(
                ProviderCredentialValue(
                    ProviderCredentialIds.ANIMESKIP,
                    PROVIDER_CLIENT_ID_FIELD,
                    player.animeSkipClientId.trim(),
                ),
            )
            add(
                ProviderCredentialValue(
                    ProviderCredentialIds.INTRODB,
                    PROVIDER_API_KEY_FIELD,
                    player.introDbApiKey.trim(),
                ),
            )
        },
    )

    private fun applySnapshot(
        snapshot: ProviderCredentialSnapshot,
        expectedScope: ProviderCredentialScope,
    ): Boolean {
        return withCurrentScope(expectedScope) {
            snapshot.values.forEach { credential ->
                when {
                    credential.provider.startsWith("debrid:") -> {
                        DebridSettingsRepository.setProviderApiKey(
                            credential.provider.substringAfter("debrid:"),
                            credential.value,
                        )
                    }
                    credential.provider == ProviderCredentialIds.TMDB -> {
                        TmdbSettingsRepository.setApiKey(credential.value)
                    }
                    credential.provider == ProviderCredentialIds.MDBLIST -> {
                        MdbListSettingsRepository.setApiKey(credential.value)
                    }
                    credential.provider == ProviderCredentialIds.ANIMESKIP -> {
                        PlayerSettingsRepository.setAnimeSkipClientId(credential.value)
                    }
                    credential.provider == ProviderCredentialIds.INTRODB -> {
                        PlayerSettingsRepository.setIntroDbApiKey(credential.value)
                    }
                }
            }
            true
        } == true
    }

    private suspend fun handleLocalSnapshot(observation: ScopedCredentialObservation) {
        if (isApplyingRemote) return
        syncMutex.withLock {
            val credentialScope = observation.scope
            val snapshot = observation.snapshot
            val baseline = withCurrentScope(credentialScope) {
                if (snapshot != currentSnapshot(snapshot.profileId)) return@withCurrentScope null
                synchronized(stateLock) {
                    val previous = observedSnapshots.put(credentialScope.baselineScope, snapshot)
                    if (previous == null) {
                        if (credentialScope.baselineScope !in baselineSnapshots) {
                            baselineSnapshots[credentialScope.baselineScope] = snapshot
                        }
                        null
                    } else if (previous == snapshot) {
                        null
                    } else {
                        baselineSnapshots.getOrPut(credentialScope.baselineScope) { previous }
                    }
                }
            } ?: return@withLock
            if (baseline == snapshot) return@withLock

            try {
                if (!pushSnapshot(snapshot, credentialScope)) return@withLock
                withCurrentScope(credentialScope) {
                    synchronized(stateLock) { baselineSnapshots[credentialScope.baselineScope] = snapshot }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                AuthRepository.signOutIfSessionInvalid(
                    error,
                    "Provider credential push",
                    credentialScope.identity,
                )
                log.e(error) { "Failed to push provider credentials for profile ${snapshot.profileId}" }
            }
        }
    }

    private fun currentScope(profileId: Int): ProviderCredentialScope? {
        val identity = AuthRepository.captureOpenSessionIdentity()
            ?.takeIf { session -> !session.isAnonymous }
            ?: return null
        val settingsOwner = ProfileRepository.captureProfileSettingsOwner(profileId) ?: return null
        val scope = ProviderCredentialScope(identity, profileId, settingsOwner)
        return scope.takeIf(::isCurrentScope)
    }

    /** Serialize the synchronous local read/write with both account reset and profile transition. */
    private fun <T> withCurrentScope(expected: ProviderCredentialScope, block: () -> T): T? {
        var result: T? = null
        AuthRepository.runIfOpenSessionIdentityCurrent(expected.identity) {
            result = ProfileRepository.runIfCurrentSettingsOwner(expected.settingsOwner, block)
        }
        return result
    }

    private fun isCurrentScope(expected: ProviderCredentialScope): Boolean =
        isAuthSessionIdentityCurrentForProfile(
            expectedProfileId = expected.profileId,
            currentProfileId = ProfileRepository.activeProfileId,
            expectedIdentity = expected.identity,
            currentIdentity = AuthRepository.captureOpenSessionIdentity(),
        ) && ProfileRepository.runIfCurrentSettingsOwner(expected.settingsOwner) { true } == true

    private fun ensureRepositoriesLoaded() {
        DebridSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.ensureLoaded()
    }
}
