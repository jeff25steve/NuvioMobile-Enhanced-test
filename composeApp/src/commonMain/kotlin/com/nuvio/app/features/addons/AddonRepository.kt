package com.nuvio.app.features.addons

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState

import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.sync.putSyncOriginClientId
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.catalog.CatalogRetentionLease
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

@Serializable
private data class AddonRow(
    val url: String,
    val name: String? = null,
    val enabled: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

@Serializable
private data class AddonPushItem(
    val url: String,
    val name: String = "",
    val enabled: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

private const val ADDON_PUSH_DEBOUNCE_MS = 500L

/**
 * Resolves the localized error label without allowing a resource-reader failure
 * to escape a long-lived background refresh coroutine. Cancellation must still
 * propagate so profile changes and shutdown can stop the worker promptly.
 */
internal suspend fun loadAddonRefreshFailureFallback(
    loadLocalizedMessage: suspend () -> String,
): String? = try {
    loadLocalizedMessage()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

internal fun shouldPushAddonsToServer(authState: AuthState): Boolean =
    authState is AuthState.Authenticated && !authState.isAnonymous

object AddonRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("AddonRepository")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _uiState = MutableStateFlow(AddonsUiState())
    val uiState: StateFlow<AddonsUiState> = _uiState.asStateFlow()

    private var initialized = false
    private var personMetaSnapshot: AddonPersonSnapshot? = null
    private var currentProfileId: Int = 1
    private val activeRefreshJobs = AddonRefreshJobs()
    private val profileOperationGate = AddonProfileOperationGate()
    private val pushJobsLock = SynchronizedObject()
    private val pushJobsByProfile = mutableMapOf<Int, Job>()

    fun initialize() {
        val activeProfileId = ProfileRepository.activeProfileId
        val operation = activateProfile(activeProfileId) ?: return
        var storedUrls: List<String> = emptyList()
        var existingByUrl: Map<String, ManagedAddon> = emptyMap()
        var enabledByUrl: Map<String, Boolean> = emptyMap()
        val loaded = runIfCurrent(operation) {
            if (!initialized || currentProfileId != operation.profileId) {
                currentProfileId = operation.profileId
                storedUrls = dedupeManifestUrls(AddonStorage.loadInstalledAddonUrls(operation.profileId))
                enabledByUrl = loadLocalEnabledStates(operation.profileId)
                existingByUrl = _uiState.value.addons.associateBy(ManagedAddon::manifestUrl)
                _uiState.value = if (storedUrls.isEmpty()) {
                    AddonsUiState()
                } else {
                    AddonsUiState(
                        addons = storedUrls.map { manifestUrl ->
                            existingByUrl[manifestUrl].toPendingAddon(
                                manifestUrl = manifestUrl,
                                enabled = enabledByUrl[manifestUrl],
                            )
                        },
                    )
                }
                // Numeric local storage does not prove which exact profile record installed these URLs.
                personMetaSnapshot = null
                initialized = true
            } else {
                existingByUrl = _uiState.value.addons.associateBy(ManagedAddon::manifestUrl)
            }
        }
        if (!loaded || !isCurrentOperation(operation)) return

        log.d { "initialize() — local addon count: ${storedUrls.size}" }
        InAppLogger.info("Addons/Repository", "initialize profile=${operation.profileId} localAddons=${storedUrls.size}")
        if (storedUrls.isEmpty()) return

        storedUrls.forEach { manifestUrl ->
            if (!isCurrentOperation(operation)) return@forEach
            val existing = existingByUrl[manifestUrl]
            val addon = _uiState.value.addons.firstOrNull { it.manifestUrl == manifestUrl }
            if (addon?.enabled == true && (existing == null || (addon.manifest == null && !addon.isRefreshing))) {
                refreshAddon(manifestUrl, operation)
            }
        }
    }

    fun onProfileChanged(profileId: Int) {
        val effectiveProfileId = resolveEffectiveProfileId(profileId)
        if (profileOperationGate.current(effectiveProfileId) != null && initialized) return
        InAppLogger.info(
            "Addons/Repository",
            "profile changed requested=$profileId effective=$effectiveProfileId previous=$currentProfileId",
        )
        profileOperationGate.invalidate(effectiveProfileId) {
            cancelActiveRefreshes()
            currentProfileId = effectiveProfileId
            initialized = false
            personMetaSnapshot = null
            _uiState.value = AddonsUiState()
        }
    }

    fun beginAccountCleanup() {
        profileOperationGate.beginAccountCleanup {
            cancelActiveRefreshes()
            val pushJobs = synchronized(pushJobsLock) {
                pushJobsByProfile.values.toList().also { pushJobsByProfile.clear() }
            }
            pushJobs.forEach(Job::cancel)
            currentProfileId = 1
            initialized = false
            personMetaSnapshot = null
            _uiState.value = AddonsUiState()
        }
    }

    fun endAccountCleanup() {
        profileOperationGate.endAccountCleanup()
    }

    fun clearLocalState() {
        InAppLogger.info("Addons/Repository", "clear local in-memory state")
        profileOperationGate.invalidate(1) {
            cancelActiveRefreshes()
            currentProfileId = 1
            initialized = false
            personMetaSnapshot = null
            _uiState.value = AddonsUiState()
        }
        val pushJobs = synchronized(pushJobsLock) {
            pushJobsByProfile.values.toList().also { pushJobsByProfile.clear() }
        }
        pushJobs.forEach(Job::cancel)
    }

    suspend fun pullFromServer(profileId: Int) {
        if (profileId != ProfileRepository.activeProfileId) return
        val operation = activateProfile(profileId) ?: return
        // Associate only with the owner at the start of this existing authorized server pull.
        val snapshotOwner = capturePersonMetaSnapshotOwner(operation.profileId)
        val client = SupabaseProvider.client
        log.i { "pullFromServer() — profileId=${operation.profileId}, initialized=$initialized" }
        InAppLogger.info(
            "Addons/Repository",
            "pullFromServer profile=${operation.profileId} initialized=$initialized",
        )

        runCatchingUnlessCancelled {
            val rows = client.postgrest
                .from("addons")
                .select {
                    filter { eq("profile_id", operation.profileId) }
                    order("sort_order", Order.ASCENDING)
                }
                .decodeList<AddonRow>()
            if (!isCurrentOperation(operation)) return@runCatchingUnlessCancelled

            val rowsByUrl = linkedMapOf<String, AddonRow>()
            rows.forEach { row ->
                val manifestUrl = ensureManifestSuffix(row.url)
                if (!rowsByUrl.containsKey(manifestUrl)) {
                    rowsByUrl[manifestUrl] = row.copy(url = manifestUrl)
                }
            }

            val urls = rowsByUrl.keys.toList()
            log.i { "pullFromServer() — server returned ${rows.size} addons" }
            InAppLogger.info("Addons/Repository", "pullFromServer serverRows=${rows.size} uniqueUrls=${urls.size}")
            urls.forEachIndexed { i, url -> log.d { "  server[$i]: $url" } }

            val existingByUrl = _uiState.value.addons.associateBy(ManagedAddon::manifestUrl)
            val nextState = AddonsUiState(
                addons = urls.map { url ->
                    val row = rowsByUrl[url]
                    existingByUrl[url].toPendingAddon(
                        manifestUrl = url,
                        userSetName = row?.name?.takeIf { it.isNotBlank() },
                        enabled = row?.enabled,
                    )
                },
            )
            val currentSnapshotOwner = snapshotOwner?.takeIf { it.isCurrent() }
            val applied = runIfCurrent(operation) {
                _uiState.value = nextState
                persistSnapshot(operation.profileId)
                personMetaSnapshot = currentSnapshotOwner?.let { AddonPersonSnapshot(it, urls) }
                initialized = true
            }
            if (!applied) return@runCatchingUnlessCancelled

            urls.forEach { url ->
                if (!isCurrentOperation(operation)) return@forEach
                val existing = existingByUrl[url]
                val addon = _uiState.value.addons.firstOrNull { it.manifestUrl == url }
                if (addon?.enabled == true && (existing == null || (addon.manifest == null && !addon.isRefreshing))) {
                    refreshAddon(url, operation)
                }
            }
            log.i { "pullFromServer() — applied ${urls.size} addons to state" }
            InAppLogger.info("Addons/Repository", "pullFromServer applied=${urls.size}")
        }.onFailure { error ->
            log.e(error) { "pullFromServer() — FAILED" }
            InAppLogger.error("Addons/Repository", "pullFromServer failed: ${InAppLogger.throwableSummary(error)}")
        }
    }

    suspend fun awaitManifestsLoaded() {
        if (_uiState.value.addons.isEmpty()) return
        uiState.first { state ->
            state.addons.isEmpty() ||
                state.addons.any { it.manifest != null } ||
                state.addons.none { it.isRefreshing }
        }
    }

    private fun capturePersonMetaSnapshotOwner(profileId: Int): AddonPersonSnapshotOwner? =
        AddonPersonSnapshotOwner.capture(captureMetadataAccessOwner()) {
            val state = ProfileRepository.state.value
            exactAddonPersonEffectiveRow(state.activeProfile, state.profiles, profileId)
        }

    /** Capture only an already installed person endpoint from a genuinely owned snapshot. */
    /** Read-only declaration UI: exact currently published row under the admitted local owner. */
    internal fun isCurrentCapabilityRow(addon: ManagedAddon, owner: MetadataAccessOwner): Boolean =
        owner.readIfCurrent {
            val operation = currentProfileOperation() ?: return@readIfCurrent false
            readIfCurrent(operation) {
                _uiState.value.addons.any { it === addon && it.manifest === addon.manifest }
            } == true
        } == true

    internal fun capturePersonMetaLease(
        requestId: String,
        preferredProviderKey: String?,
    ): AddonPersonMetaLease? {
        if (!isAddonPersonMetaRequest(requestId)) return null
        return captureOwnedAddonSnapshotLease { addons ->
            selectPersonMetaAddon(addons, requestId, preferredProviderKey)
        }
    }

    /** Never refresh or wait for a manifest solely for optional related titles. */
    internal fun captureSimilarCatalogLease(type: String, exactTitleId: String): AddonPersonMetaLease? {
        if (!isEligibleSimilarTitleId(type, exactTitleId)) return null
        return captureOwnedAddonSnapshotLease { addons ->
            addons.firstOrNull { addon ->
                val manifest = addon.manifest
                addon.enabled && manifest != null && manifest.transportUrl == addon.manifestUrl &&
                    manifest.similarCatalogFor(type, exactTitleId) != null
            }
        }
    }

    /** A local lease for an exact, currently installed catalogue; never refreshes a provider. */
    internal fun captureCatalogRetentionLease(
        manifestUrl: String,
        type: String,
        catalogId: String,
        launchOwnerKey: Any,
    ): CatalogRetentionLease? {
        val operation = currentProfileOperation() ?: return null
        val snapshot = readIfCurrent(operation) { personMetaSnapshot } ?: return null
        if (!snapshot.owner.matchesOwnerKey(launchOwnerKey)) return null
        var selected: ManagedAddon? = null
        if (!snapshot.owner.runIfCurrent {
                runIfCurrent(operation) {
                    if (personMetaSnapshot === snapshot) {
                        selected = _uiState.value.addons.firstOrNull { addon ->
                            val manifest = addon.manifest
                            snapshot.includes(addon) && addon.enabled && addon.manifestUrl == manifestUrl &&
                                manifest != null && manifest.transportUrl == manifestUrl &&
                                manifest.catalogs.any { it.type == type && it.id == catalogId }
                        }
                    }
                }
            }
        ) return null
        val addon = selected ?: return null
        val manifest = addon.manifest ?: return null
        return CatalogRetentionLease(snapshot, addon) { action ->
            var ran = false
            snapshot.owner.runIfCurrent {
                runIfCurrent(operation) {
                    if (personMetaSnapshot === snapshot &&
                        _uiState.value.addons.any { it === addon && it.enabled && it.manifest === manifest }
                    ) {
                        action()
                        ran = true
                    }
                }
            } && ran
        }
    }

    /** One genuinely owned installed-URL snapshot, shared by optional metadata capabilities. */
    private fun captureOwnedAddonSnapshotLease(
        select: (List<ManagedAddon>) -> ManagedAddon?,
    ): AddonPersonMetaLease? {
        val operation = currentProfileOperation() ?: return null
        val snapshot = readIfCurrent(operation) { personMetaSnapshot } ?: return null
        // Never acquire account/profile owner locks while holding the add-on profile gate.
        if (!snapshot.owner.isCurrent()) return null
        var selected: ManagedAddon? = null
        if (!runIfCurrent(operation) {
                if (personMetaSnapshot === snapshot) {
                    selected = select(_uiState.value.addons.filter(snapshot::includes))
                }
            }
        ) return null
        val addon = selected ?: return null
        val manifest = addon.manifest ?: return null
        if (!snapshot.owner.isCurrent()) return null
        return AddonPersonMetaLease(manifest) {
            if (!snapshot.owner.isCurrent()) {
                false
            } else {
                var retained = false
                runIfCurrent(operation) {
                    retained = personMetaSnapshot === snapshot &&
                        _uiState.value.addons.any { it === addon && it.enabled && it.manifest === manifest }
                }
                retained && snapshot.owner.isCurrent()
            }
        }
    }

    private val _pendingTrackingConsent = MutableStateFlow<AddonManifest?>(null)
    val pendingTrackingConsent: StateFlow<AddonManifest?> = _pendingTrackingConsent.asStateFlow()

    fun requestTrackingConsent(manifest: AddonManifest) {
        _pendingTrackingConsent.value = manifest
    }

    fun dismissTrackingConsent() {
        _pendingTrackingConsent.value = null
    }

    suspend fun installWithTrackingConsent(manifest: AddonManifest): AddAddonResult {
        _pendingTrackingConsent.value = null
        if (isUsingPrimaryAddonsFromSecondaryProfile()) {
            return AddAddonResult.Error(getString(Res.string.profile_primary_addons_required))
        }
        if (_uiState.value.addons.any { it.manifestUrl == manifest.transportUrl }) {
            return AddAddonResult.Error(getString(Res.string.addon_already_installed))
        }
        val operation = currentProfileOperation()
            ?: throw CancellationException("Add-on profile changed before installation started")
        val applied = runIfCurrent(operation) {
            _uiState.update { current ->
                current.copy(
                    addons = current.addons + ManagedAddon(
                        manifestUrl = manifest.transportUrl,
                        manifest = manifest,
                        isRefreshing = false,
                        errorMessage = null,
                    ),
                )
            }
            persistSnapshot(operation.profileId)
        }
        if (!applied) throw CancellationException("Add-on profile changed while installing")
        pushToServer(operation)
        InAppLogger.info(
            "Addons/Repository",
            "addAddon success name=${manifest.name} url=${InAppLogger.redactUrl(manifest.transportUrl)}",
        )
        return AddAddonResult.Success(manifest)
    }

    suspend fun addAddon(rawUrl: String): AddAddonResult {
        initialize()
        val operation = currentProfileOperation()
            ?: throw CancellationException("Add-on profile changed before installation started")
        if (isUsingPrimaryAddonsFromSecondaryProfile()) {
            InAppLogger.warn("Addons/Repository", "addAddon blocked because active profile uses primary addons")
            return AddAddonResult.Error(getString(Res.string.profile_primary_addons_required))
        }
        log.i { "addAddon() — rawUrl=$rawUrl" }
        InAppLogger.info("Addons/Repository", "addAddon rawUrl=${InAppLogger.redactUrl(rawUrl)}")
        val manifestUrl = try {
            normalizeManifestUrl(rawUrl)
        } catch (error: IllegalArgumentException) {
            InAppLogger.warn(
                "Addons/Repository",
                "addAddon invalid url=${InAppLogger.redactUrl(rawUrl)} error=${error.message.orEmpty()}",
            )
            return AddAddonResult.Error(error.message ?: getString(Res.string.addon_invalid_url))
        }
        InAppLogger.debug("Addons/Repository", "addAddon normalized=${InAppLogger.redactUrl(manifestUrl)}")

        val alreadyInstalled = readIfCurrent(operation) {
            _uiState.value.addons.any { it.manifestUrl == manifestUrl }
        } ?: throw CancellationException("Add-on profile changed before installation started")
        if (alreadyInstalled) {
            InAppLogger.warn("Addons/Repository", "addAddon duplicate url=${InAppLogger.redactUrl(manifestUrl)}")
            return AddAddonResult.Error(getString(Res.string.addon_already_installed))
        }

        val syncClient = SupabaseProvider.client
        val manifest = try {
            withContext(Dispatchers.Default) {
                InAppLogger.info("Addons/Manifest", "GET ${InAppLogger.redactUrl(manifestUrl)} reason=add")
                val payload = fetchAddonResponseText(manifestUrl)
                InAppLogger.info("Addons/Manifest", "GET ${InAppLogger.redactUrl(manifestUrl)} ok chars=${payload.length} reason=add")
                AddonManifestParser.parse(
                    manifestUrl = manifestUrl,
                    payload = payload,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            InAppLogger.error(
                "Addons/Manifest",
                "GET ${InAppLogger.redactUrl(manifestUrl)} failed reason=add: ${InAppLogger.throwableSummary(error)}",
            )
            return AddAddonResult.Error(error.message ?: getString(Res.string.addon_load_manifest_failed))
        }

        if (manifest.isTrackingAddon) {
            return AddAddonResult.TrackingConsentRequired(manifest)
        }
        val applied = runIfCurrent(operation) {
            _uiState.update { current ->
                current.copy(
                    addons = current.addons + ManagedAddon(
                        manifestUrl = manifestUrl,
                        manifest = manifest,
                        isRefreshing = false,
                        errorMessage = null,
                    ),
                )
            }
            persistSnapshot(operation.profileId)
        }
        if (!applied) throw CancellationException("Add-on profile changed while installing")
        pushToServer(operation, syncClient)
        InAppLogger.info(
            "Addons/Repository",
            "addAddon success name=${manifest.name} url=${InAppLogger.redactUrl(manifestUrl)}",
        )
        return AddAddonResult.Success(manifest)
    }

    fun removeAddon(manifestUrl: String) {
        initialize()
        if (isUsingPrimaryAddonsFromSecondaryProfile()) {
            InAppLogger.warn("Addons/Repository", "removeAddon blocked because active profile uses primary addons")
            return
        }
        val operation = currentProfileOperation() ?: return
        log.i { "removeAddon() — $manifestUrl" }
        var changed = false
        val applied = runIfCurrent(operation) {
            _uiState.update { current ->
                val updatedAddons = current.addons.filterNot { it.manifestUrl == manifestUrl }
                changed = updatedAddons.size != current.addons.size
                if (changed) current.copy(addons = updatedAddons) else current
            }
            if (changed) persistSnapshot(operation.profileId)
        }
        if (!applied || !changed) return
        InAppLogger.info("Addons/Repository", "removeAddon removed=$changed url=${InAppLogger.redactUrl(manifestUrl)}")
        pushToServer(operation)
    }

    fun moveAddon(fromIndex: Int, toIndex: Int) {
        initialize()
        if (isUsingPrimaryAddonsFromSecondaryProfile()) {
            InAppLogger.warn("Addons/Repository", "moveAddon blocked because active profile uses primary addons")
            return
        }
        val operation = currentProfileOperation() ?: return
        var movedUrl: String? = null
        var changed = false
        val applied = runIfCurrent(operation) {
            _uiState.update { current ->
                val addons = current.addons
                if (
                    fromIndex !in addons.indices ||
                    toIndex !in addons.indices ||
                    fromIndex == toIndex
                ) {
                    InAppLogger.debug(
                        "Addons/Repository",
                        "moveAddon ignored from=$fromIndex to=$toIndex count=${addons.size}",
                    )
                    return@update current
                }

                val reordered = addons.toMutableList()
                val movingAddon = reordered.removeAt(fromIndex)
                movedUrl = movingAddon.manifestUrl
                reordered.add(toIndex, movingAddon)
                changed = true
                current.copy(addons = reordered)
            }
            if (changed) persistSnapshot(operation.profileId)
        }
        if (!applied || !changed) return
        movedUrl?.let { url ->
            InAppLogger.info("Addons/Repository", "moveAddon from=$fromIndex to=$toIndex url=${InAppLogger.redactUrl(url)}")
        }
        pushToServer(operation)
    }

    fun setAddonEnabled(manifestUrl: String, enabled: Boolean) {
        initialize()
        if (isUsingPrimaryAddonsFromSecondaryProfile()) {
            InAppLogger.warn("Addons/Repository", "setAddonEnabled blocked because active profile uses primary addons")
            return
        }
        val operation = currentProfileOperation() ?: return
        var changed = false
        var shouldRefresh = false
        val applied = runIfCurrent(operation) {
            _uiState.update { current ->
                current.copy(
                    addons = current.addons.map { addon ->
                        if (addon.manifestUrl != manifestUrl || addon.enabled == enabled) {
                            addon
                        } else {
                            changed = true
                            shouldRefresh = enabled && addon.manifest == null && !addon.isRefreshing
                            addon.copy(enabled = enabled)
                        }
                    },
                )
            }
            if (changed) persistSnapshot(operation.profileId)
        }
        InAppLogger.info(
            "Addons/Repository",
            "setAddonEnabled enabled=$enabled changed=$changed shouldRefresh=$shouldRefresh url=${InAppLogger.redactUrl(manifestUrl)}",
        )
        if (!applied || !changed) return
        pushToServer(operation)
        if (shouldRefresh) {
            refreshAddon(manifestUrl, operation)
        }
    }

    fun refreshAll() {
        initialize()
        val operation = currentProfileOperation() ?: return
        val enabledAddons = _uiState.value.addons.filter { it.enabled }.distinctBy { it.manifestUrl }
        InAppLogger.info("Addons/Repository", "refreshAll enabledCount=${enabledAddons.size}")
        enabledAddons.forEach { addon ->
            if (!isCurrentOperation(operation)) return@forEach
            refreshAddon(
                manifestUrl = addon.manifestUrl,
                operation = operation,
                forceRefresh = true,
            )
        }
    }

    fun refreshAddon(
        manifestUrl: String,
        forceRefresh: Boolean = false,
    ) {
        initialize()
        val operation = currentProfileOperation() ?: return
        refreshAddon(manifestUrl, operation, forceRefresh)
    }

    private fun refreshAddon(
        manifestUrl: String,
        operation: AddonProfileOperation,
        forceRefresh: Boolean = false,
    ) {
        var refreshJob: Job? = null
        val scheduled = runIfCurrent(operation) {
            val candidateJob = scope.launch(start = CoroutineStart.LAZY) {
                val result = runCatchingUnlessCancelled {
                    InAppLogger.info("Addons/Manifest", "GET ${InAppLogger.redactUrl(manifestUrl)} reason=refresh")
                    val payload = fetchAddonResponseText(
                        url = manifestUrl,
                        forceRefresh = forceRefresh,
                    )
                    InAppLogger.info(
                        "Addons/Manifest",
                        "GET ${InAppLogger.redactUrl(manifestUrl)} ok chars=${payload.length} reason=refresh",
                    )
                    AddonManifestParser.parse(
                        manifestUrl = manifestUrl,
                        payload = payload,
                    )
                }

                val refreshFailureFallback = if (result.isFailure) {
                    loadAddonRefreshFailureFallback {
                        getString(Res.string.addon_load_manifest_failed)
                    }
                } else {
                    null
                }

                runIfCurrent(operation) {
                    _uiState.update { current ->
                        current.copy(
                            addons = current.addons.map { addon ->
                                if (addon.manifestUrl != manifestUrl) {
                                    addon
                                } else {
                                    result.fold(
                                        onSuccess = { manifest ->
                                            InAppLogger.info(
                                                "Addons/Manifest",
                                                "refresh success name=${manifest.name} url=${InAppLogger.redactUrl(manifestUrl)}",
                                            )
                                            addon.copy(
                                                manifest = manifest,
                                                isRefreshing = false,
                                                errorMessage = null,
                                            )
                                        },
                                        onFailure = { error ->
                                            InAppLogger.error(
                                                "Addons/Manifest",
                                                "refresh failed url=${InAppLogger.redactUrl(manifestUrl)}: ${InAppLogger.throwableSummary(error)}",
                                            )
                                            addon.copy(
                                                isRefreshing = false,
                                                errorMessage = error.message?.takeIf { it.isNotBlank() }
                                                    ?: refreshFailureFallback
                                                    ?: "Manifest refresh failed",
                                            )
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }

            // Claim the manifest slot before publishing the loading state. A duplicate request
            // is cancelled without clearing an error or making the UI look like new work started.
            if (activeRefreshJobs.register(manifestUrl, candidateJob)) {
                markRefreshing(manifestUrl)
                refreshJob = candidateJob
            } else {
                InAppLogger.debug(
                    "Addons/Manifest",
                    "refresh skipped active url=${InAppLogger.redactUrl(manifestUrl)}",
                )
            }
        }
        if (scheduled) {
            val job = refreshJob
            if (job != null && !job.start()) {
                // A concurrent profile invalidation can cancel the lazy job after it
                // claimed the slot but before it starts. Do not leave a phantom spinner.
                runIfCurrent(operation) {
                    _uiState.update { current ->
                        current.copy(
                            addons = current.addons.map { addon ->
                                if (addon.manifestUrl == manifestUrl) {
                                    addon.copy(isRefreshing = false)
                                } else {
                                    addon
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun pushToServer(
        operation: AddonProfileOperation,
        client: io.github.jan.supabase.SupabaseClient = SupabaseProvider.client,
    ) {
        if (isUsingPrimaryAddonsFromSecondaryProfile()) return
        if (!shouldPushAddonsToServer(AuthRepository.state.value)) return
        val authIdentity = AuthRepository.captureSessionIdentity() ?: return
        if (authIdentity.isAnonymous) return
        var addons: List<AddonPushItem>? = null
        val captured = runIfCurrent(operation) {
            addons = _uiState.value.addons
                .distinctBy { it.manifestUrl }
                .mapIndexed { index, addon ->
                    AddonPushItem(
                        url = addon.manifestUrl,
                        name = addon.userSetName?.takeIf { it.isNotBlank() } ?: addon.manifest?.name ?: "",
                        enabled = addon.enabled,
                        sortOrder = index,
                    )
                }
        }
        val snapshot = addons ?: return
        if (!captured) return

        // Use the client captured with the user action, before the debounce: a backend
        // switch must never redirect an old profile snapshot to the newly selected server.
        val profileId = operation.profileId
        var pushJob: Job? = null
        pushJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                delay(ADDON_PUSH_DEBOUNCE_MS)
                if (
                    !shouldPushAddonsToServer(AuthRepository.state.value) ||
                    AuthRepository.captureSessionIdentity() != authIdentity
                ) {
                    log.d { "pushToServer() — skipping because the authenticated session changed or became anonymous" }
                    return@launch
                }
                log.d { "pushToServer() — profileId=$profileId, pushing ${snapshot.size} addons" }
                InAppLogger.debug("Addons/Repository", "pushToServer profile=$profileId count=${snapshot.size}")
                val params = buildJsonObject {
                    put("p_profile_id", profileId)
                    put("p_addons", json.encodeToJsonElement(snapshot))
                    putSyncOriginClientId()
                }
                client.postgrest.rpc("sync_push_addons", params)
                log.d { "pushToServer() — success" }
                InAppLogger.info("Addons/Repository", "pushToServer success count=${snapshot.size}")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.e(error) { "pushToServer() — FAILED" }
                InAppLogger.error("Addons/Repository", "pushToServer failed: ${InAppLogger.throwableSummary(error)}")
            } finally {
                synchronized(pushJobsLock) {
                    if (pushJobsByProfile[profileId] === pushJob) {
                        pushJobsByProfile.remove(profileId)
                    }
                }
            }
        }
        var previous: Job? = null
        val queued = runIfCurrent(operation) {
            previous = synchronized(pushJobsLock) {
                pushJobsByProfile.put(profileId, pushJob!!)
            }
        }
        if (!queued) {
            pushJob?.cancel()
            return
        }
        previous?.cancel()
        pushJob!!.start()
    }

    private fun markRefreshing(manifestUrl: String) {
        _uiState.update { current ->
            current.copy(
                addons = current.addons.map { addon ->
                    if (addon.manifestUrl == manifestUrl) {
                        addon.copy(
                            isRefreshing = true,
                            errorMessage = null,
                        )
                    } else {
                        addon
                    }
                },
            )
        }
    }

    private fun persistSnapshot(profileId: Int) {
        val addons = _uiState.value.addons
        AddonStorage.saveInstalledAddonUrls(
            profileId,
            dedupeManifestUrls(addons.map { it.manifestUrl }),
        )
        AddonStorage.saveAddonEnabledStates(
            profileId,
            addons.associate { it.manifestUrl to it.enabled },
        )
    }

    private fun loadLocalEnabledStates(profileId: Int): Map<String, Boolean> =
        AddonStorage.loadAddonEnabledStates(profileId)
            .mapKeys { (url, _) -> ensureManifestSuffix(url) }

    private fun activateProfile(requestedProfileId: Int): AddonProfileOperation? {
        if (requestedProfileId != ProfileRepository.activeProfileId) return null
        val effectiveProfileId = resolveEffectiveProfileId(requestedProfileId)
        profileOperationGate.current(effectiveProfileId)?.let { return it }
        return profileOperationGate.invalidate(effectiveProfileId) {
            cancelActiveRefreshes()
            currentProfileId = effectiveProfileId
            initialized = false
            personMetaSnapshot = null
            _uiState.value = AddonsUiState()
        }
    }

    private fun <T> readIfCurrent(
        operation: AddonProfileOperation,
        block: () -> T,
    ): T? {
        var result: T? = null
        if (!runIfCurrent(operation) {
                result = block()
            }
        ) {
            return null
        }
        return result
    }

    private fun currentProfileOperation(): AddonProfileOperation? {
        val effectiveProfileId = resolveEffectiveProfileId(ProfileRepository.activeProfileId)
        return profileOperationGate.current(effectiveProfileId)
    }

    private fun isCurrentOperation(operation: AddonProfileOperation): Boolean =
        resolveEffectiveProfileId(ProfileRepository.activeProfileId) == operation.profileId &&
            profileOperationGate.isCurrent(operation)

    private fun runIfCurrent(
        operation: AddonProfileOperation,
        block: () -> Unit,
    ): Boolean {
        var ran = false
        val current = profileOperationGate.runIfCurrent(operation) {
            if (resolveEffectiveProfileId(ProfileRepository.activeProfileId) == operation.profileId) {
                block()
                ran = true
            }
        }
        return current && ran
    }

    private fun cancelActiveRefreshes() = activeRefreshJobs.cancelAll()

    private fun resolveEffectiveProfileId(profileId: Int): Int {
        val active = ProfileRepository.state.value.activeProfile
        return if (active != null && active.profileIndex != 1 && active.usesPrimaryAddons) 1 else profileId
    }

    private fun isUsingPrimaryAddonsFromSecondaryProfile(): Boolean {
        val active = ProfileRepository.state.value.activeProfile
        return active != null && active.profileIndex != 1 && active.usesPrimaryAddons
    }
}

private fun ManagedAddon?.toPendingAddon(
    manifestUrl: String,
    userSetName: String? = null,
    enabled: Boolean? = null,
): ManagedAddon =
    when {
        this == null -> ManagedAddon(
            manifestUrl = manifestUrl,
            isRefreshing = enabled ?: true,
            userSetName = userSetName,
            enabled = enabled ?: true,
        )
        manifest != null -> copy(
            manifestUrl = manifestUrl,
            isRefreshing = false,
            userSetName = userSetName ?: this.userSetName,
            enabled = enabled ?: this.enabled,
        )
        isRefreshing -> copy(
            manifestUrl = manifestUrl,
            userSetName = userSetName ?: this.userSetName,
            enabled = enabled ?: this.enabled,
        )
        else -> copy(
            manifestUrl = manifestUrl,
            isRefreshing = enabled ?: this.enabled,
            errorMessage = null,
            userSetName = userSetName ?: this.userSetName,
            enabled = enabled ?: this.enabled,
        )
    }

private fun dedupeManifestUrls(urls: List<String>): List<String> =
    urls.map(::ensureManifestSuffix).distinct()

private fun ensureManifestSuffix(url: String): String {
    val path = url.substringBefore("?").trimEnd('/')
    val query = url.substringAfter("?", "")
    val withSuffix = if (path.endsWith("/manifest.json")) path else "$path/manifest.json"
    return if (query.isEmpty()) withSuffix else "$withSuffix?$query"
}

private fun normalizeManifestUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    require(trimmed.isNotEmpty()) { runBlocking { getString(Res.string.addons_error_enter_url) } }

    val normalizedScheme = when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
        trimmed.startsWith("stremio://") -> "https://${trimmed.removePrefix("stremio://")}"
        else -> "https://$trimmed"
    }

    val withoutFragment = normalizedScheme.substringBefore("#")
    val query = withoutFragment.substringAfter("?", "")
    val path = withoutFragment.substringBefore("?").trimEnd('/')
    val manifestPath = if (path.endsWith("/manifest.json")) {
        path
    } else {
        "$path/manifest.json"
    }

    return if (query.isEmpty()) manifestPath else "$manifestPath?$query"
}

