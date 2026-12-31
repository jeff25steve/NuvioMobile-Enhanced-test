package com.nuvio.app.features.trakt

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.AuthOperationGeneration
import com.nuvio.app.features.tracking.TrackingAuthProvider
import com.nuvio.app.features.tracking.TrackingCapability
import com.nuvio.app.features.tracking.TrackingProviderDescriptor
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.runBlocking
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

object TraktAuthRepository : TrackingAuthProvider {
    private const val API_BASE_URL = "https://api.trakt.tv"
    private const val AUTH_BASE_URL = "https://auth.trakt.tv"
    internal const val ACTIVATE_URL = "https://auth.trakt.tv/activate"
    private const val API_VERSION = "2"
    private const val DEVICE_CODE_PREFIX = "device:"
    private const val DEVICE_CODE_SEPARATOR = "|"
    private const val DEFAULT_DEVICE_POLL_INTERVAL_SECONDS = 5
    private const val DEFAULT_DEVICE_EXPIRES_IN_SECONDS = 600
    private const val AUTH_METHOD_PAYLOAD_KEY = "authentication_method"

    private val log = Logger.withTag("TraktAuth")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()
    private val authorizationMutex = Mutex()

    private val _uiState = MutableStateFlow(TraktAuthUiState())
    val uiState: StateFlow<TraktAuthUiState> = _uiState.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    override val descriptor = TrackingProviderDescriptor(
        id = TrackingProviderId.TRAKT,
        displayName = "Trakt",
        capabilities = setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.COMMENTS,
            TrackingCapability.RECOMMENDATIONS,
            TrackingCapability.RATINGS,
        ),
    )

    init {
        TrackingProviderRegistry.register(this)
    }

    private var hasLoaded = false
    private var currentProfileId: Int = 1
    private val authOperationGeneration = AuthOperationGeneration()
    private val libraryReadAccountRevision = TraktLibraryReadAccountRevision()
    private var authState = TraktAuthState()
    private var authenticationMethod = TraktAuthenticationMethod.BROWSER_REDIRECT
    private var devicePollingJob: Job? = null

    override fun ensureLoaded() {
        ensureLoaded(ProfileRepository.activeProfileId)
    }

    override fun onProfileChanged() {
        onProfileChanged(ProfileRepository.activeProfileId)
    }

    fun ensureLoaded(profileId: Int) {
        if (hasLoaded && currentProfileId == profileId) return
        loadFromDisk(profileId)
    }

    fun onProfileChanged(profileId: Int) {
        loadFromDisk(profileId)
    }

    override fun clearLocalState() {
        authOperationGeneration.advance {
            devicePollingJob?.cancel()
            devicePollingJob = null
            TraktWatchedShowSnapshotRepository.clear()
            hasLoaded = false
            currentProfileId = 1
            authState = TraktAuthState()
            authenticationMethod = TraktAuthenticationMethod.BROWSER_REDIRECT
            publish()
        }
    }

    override fun removeStoredProfile(profileId: Int) {
        if (currentProfileId == profileId) {
            authOperationGeneration.advance {
                devicePollingJob?.cancel()
                devicePollingJob = null
                TraktWatchedShowSnapshotRepository.clear()
                authState = TraktAuthState()
                authenticationMethod = TraktAuthenticationMethod.BROWSER_REDIRECT
                hasLoaded = false
                TraktAuthStorage.removeProfile(profileId)
                publish(isLoading = false, statusMessage = null, errorMessage = null)
            }
        } else {
            TraktAuthStorage.removeProfile(profileId)
        }
    }

    fun snapshot(profileId: Int = ProfileRepository.activeProfileId): TraktAuthUiState {
        ensureLoaded(profileId)
        return _uiState.value
    }

    fun hasRequiredCredentials(): Boolean = TraktConfig.CLIENT_ID.isNotBlank()

    internal fun selectedAuthenticationMethod(profileId: Int = ProfileRepository.activeProfileId): TraktAuthenticationMethod {
        ensureLoaded(profileId)
        return authenticationMethod
    }

    internal fun setAuthenticationMethod(
        method: TraktAuthenticationMethod,
        profileId: Int = ProfileRepository.activeProfileId,
    ) {
        ensureLoaded(profileId)
        if (authenticationMethod == method) return

        authOperationGeneration.advance {
            devicePollingJob?.cancel()
            devicePollingJob = null
            authenticationMethod = method
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    fun onConnectRequested(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        if (!hasRequiredCredentials()) {
            publish(errorMessage = localizedString(Res.string.trakt_missing_credentials))
            return null
        }

        var authorizationUrl: String? = null
        authOperationGeneration.advance { generation ->
            devicePollingJob?.cancel()
            devicePollingJob = null
            clearPendingAuthorization()

            when (authenticationMethod) {
                TraktAuthenticationMethod.BROWSER_REDIRECT -> {
                    val pkce = generateTraktPkceMaterial()
                    authState = authState.copy(
                        pendingAuthorizationState = pkce.state,
                        pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
                        pendingCodeVerifier = pkce.verifier,
                    )
                    persist(profileId)
                    publish(
                        statusMessage = localizedString(Res.string.trakt_complete_sign_in_browser),
                        errorMessage = null,
                    )
                    authorizationUrl = buildTraktAuthorizationUrl(
                        clientId = TraktConfig.CLIENT_ID,
                        redirectUri = TraktConfig.REDIRECT_URI,
                        material = pkce,
                    )
                }

                TraktAuthenticationMethod.DEVICE_CODE -> {
                    publish(
                        isLoading = true,
                        statusMessage = localizedString(Res.string.trakt_device_request_code),
                        errorMessage = null,
                    )
                    scope.launch {
                        startDeviceAuthorization(profileId, generation)
                    }
                }
            }
        }
        return authorizationUrl
    }

    fun pendingAuthorizationUrl(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        val pendingState = authState.pendingAuthorizationState ?: return null
        if (pendingState.startsWith(DEVICE_CODE_PREFIX)) return ACTIVATE_URL
        val verifier = authState.pendingCodeVerifier?.takeIf(String::isNotBlank) ?: return null
        return runCatching {
            buildTraktAuthorizationUrl(
                clientId = TraktConfig.CLIENT_ID,
                redirectUri = TraktConfig.REDIRECT_URI,
                verifier = verifier,
                state = pendingState,
            )
        }.getOrNull()
    }

    internal fun pendingDeviceUserCode(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        return pendingDeviceAuthorization()?.userCode
    }

    fun onCancelAuthorization(profileId: Int = ProfileRepository.activeProfileId) {
        ensureLoaded(profileId)
        authOperationGeneration.advance {
            devicePollingJob?.cancel()
            devicePollingJob = null
            clearPendingAuthorization()
            persist(profileId)
            publish(statusMessage = null, errorMessage = null, isLoading = false)
        }
    }

    fun onCancelDeviceFlow(profileId: Int = ProfileRepository.activeProfileId) {
        onCancelAuthorization(profileId)
    }

    fun onAuthLaunchFailed(reason: String) {
        publish(errorMessage = reason)
    }

    fun onAuthCallbackReceived(callbackUrl: String) {
        val profileId = ProfileRepository.activeProfileId
        ensureLoaded(profileId)
        if (!pendingDeviceCode().isNullOrBlank()) return
        if (!callbackUrl.startsWith("${TraktConfig.REDIRECT_URI}?", ignoreCase = true) &&
            !callbackUrl.equals(TraktConfig.REDIRECT_URI, ignoreCase = true)
        ) {
            return
        }

        val generation = authOperationGeneration.current()
        scope.launch {
            completeAuthorizationFromCallback(callbackUrl, profileId, generation)
        }
    }

    override fun handleAuthCallback(url: String): Boolean {
        if (!isTraktAuthCallback(url)) return false
        onAuthCallbackReceived(url)
        return true
    }

    private fun isTraktAuthCallback(url: String): Boolean =
        url == TraktConfig.REDIRECT_URI || url.startsWith("${TraktConfig.REDIRECT_URI}?")

    suspend fun authorizedHeaders(profileId: Int = currentProfileId): Map<String, String>? {
        ensureLoaded(profileId)
        if (!authState.isAuthenticated) return null

        val hasValidToken = refreshTokenIfNeeded(force = false, profileId = profileId)
        if (!hasValidToken) return null

        val accessToken = authState.accessToken?.trim().orEmpty()
        if (accessToken.isBlank()) return null

        return mapOf(
            "trakt-api-version" to API_VERSION,
            "trakt-api-key" to TraktConfig.CLIENT_ID,
            "Authorization" to "Bearer $accessToken",
        )
    }

    /**
     * A library page chain must keep the original Trakt account authorization.
     * The caller's repository generation is checked outside the auth gate.
     */
    internal suspend fun authorizedLibraryRead(
        profileId: Int,
        callerCurrent: () -> Boolean,
    ): TraktLibraryReadAuthority? {
        if (!callerCurrent() || ProfileRepository.activeProfileId != profileId) return null
        ensureLoaded(profileId)
        val stamp = readCurrentLibraryStamp(profileId) { it } ?: return null
        if (!callerCurrent()) return null
        if (!refreshTokenIfNeeded(false, profileId, expectedReadStamp = stamp)) return null
        val headers = authOperationGeneration.read { current ->
            if (libraryReadAccountRevision.stamp(current, authState.libraryCacheBinding) != stamp || currentProfileId != profileId ||
                ProfileRepository.activeProfileId != profileId || !authState.isAuthenticated
            ) null else {
                val accessToken = authState.accessToken?.trim().orEmpty()
                if (accessToken.isBlank()) null else mapOf(
                    "trakt-api-version" to API_VERSION,
                    "trakt-api-key" to TraktConfig.CLIENT_ID,
                    "Authorization" to "Bearer $accessToken",
                )
            }
        } ?: return null
        if (!callerCurrent()) return null
        return TraktLibraryReadAuthority(headers, stamp) { action ->
            var admitted = false
            authOperationGeneration.commitIfCurrent(stamp.generation) {
                if (libraryReadAccountRevision.stamp(stamp.generation, authState.libraryCacheBinding) == stamp &&
                    currentProfileId == profileId && ProfileRepository.activeProfileId == profileId &&
                    authState.isAuthenticated
                ) {
                    action()
                    admitted = true
                }
            }
            admitted
        }.takeIf { it.isCurrent() }
    }

    /** Non-loading observation for existing cache-window admission. */
    internal fun <T> readCurrentLibraryStamp(profileId: Int, action: (TraktLibraryReadStamp) -> T): T? =
        authOperationGeneration.read { generation ->
            if (hasLoaded && currentProfileId == profileId && ProfileRepository.activeProfileId == profileId &&
                authState.isAuthenticated
            ) action(libraryReadAccountRevision.stamp(generation, authState.libraryCacheBinding)) else null
        }

    suspend fun refreshUserSettings(profileId: Int = currentProfileId): String? {
        ensureLoaded(profileId)
        val generation = authOperationGeneration.current()
        return refreshUserSettingsForGeneration(profileId, generation)
    }

    private suspend fun refreshUserSettingsForGeneration(profileId: Int, generation: Long): String? {
        if (!authOperationGeneration.isCurrent(generation) || currentProfileId != profileId) return null
        if (!authState.isAuthenticated || !refreshTokenIfNeeded(force = false, profileId = profileId)) return null
        if (!authOperationGeneration.isCurrent(generation) || currentProfileId != profileId) return null
        val accessToken = authState.accessToken?.trim().orEmpty()
        if (accessToken.isBlank()) return null
        val headers = mapOf(
            "trakt-api-version" to API_VERSION,
            "trakt-api-key" to TraktConfig.CLIENT_ID,
            "Authorization" to "Bearer $accessToken",
        )
        val response = runCatching {
            httpGetTextWithHeaders(
                url = "$API_BASE_URL/users/settings",
                headers = headers,
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to fetch Trakt user settings: ${error.message}" }
        }.getOrNull() ?: return null

        val parsed = runCatching {
            json.decodeFromString<TraktUserSettingsResponse>(response)
        }.getOrNull() ?: return null

        var username: String? = null
        val committed = authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId) {
                authState = authState.copy(
                    username = parsed.user?.username,
                    userSlug = parsed.user?.ids?.slug,
                )
                persist(profileId)
                publish()
                username = authState.username
            }
        }
        return username.takeIf { committed }
    }

    fun onDisconnectRequested(profileId: Int = currentProfileId) {
        ensureLoaded(profileId)
        var generation = 0L
        var token: String? = null
        authOperationGeneration.advance { nextGeneration ->
            generation = nextGeneration
            devicePollingJob?.cancel()
            devicePollingJob = null
            token = authState.accessToken?.takeIf(String::isNotBlank)
        }
        scope.launch {
            disconnect(profileId, generation, token)
        }
    }

    private suspend fun startDeviceAuthorization(
        profileId: Int,
        generation: Long,
    ) {
        val requestBody = json.encodeToString(
            TraktDeviceCodeRequest(
                clientId = TraktConfig.CLIENT_ID,
            ),
        )

        val response = runCatching {
            httpPostJsonWithHeaders(
                url = "$AUTH_BASE_URL/oauth/device/code",
                body = requestBody,
                headers = emptyMap(),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to request Trakt device code: ${error.message}" }
        }.getOrNull()

        val parsed = response?.let { payload ->
            runCatching { json.decodeFromString<TraktDeviceCodeResponse>(payload) }.getOrNull()
        }

        if (parsed == null || parsed.deviceCode.isBlank() || parsed.userCode.isBlank()) {
            authOperationGeneration.commitIfCurrent(generation) {
                if (currentProfileId == profileId) {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(
                        isLoading = false,
                        statusMessage = null,
                        errorMessage = localizedString(Res.string.trakt_device_start_failed),
                    )
                }
            }
            return
        }

        val committed = authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId) {
                authState = authState.copy(
                    pendingAuthorizationState = buildPendingDeviceAuthorizationState(parsed.deviceCode, parsed.userCode),
                    pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
                )
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = buildDeviceAuthorizationMessage(parsed),
                    errorMessage = null,
                )
            }
        }
        if (!committed || currentProfileId != profileId) return
        startDeviceTokenPolling(
            deviceCode = parsed.deviceCode,
            intervalSeconds = parsed.interval,
            expiresInSeconds = parsed.expiresIn,
            profileId = profileId,
            generation = generation,
        )
    }

    private fun startDeviceTokenPolling(
        deviceCode: String,
        intervalSeconds: Int?,
        expiresInSeconds: Int?,
        profileId: Int,
        generation: Long,
    ) {
        devicePollingJob?.cancel()
        devicePollingJob = scope.launch {
            val pollIntervalSeconds = intervalSeconds
                ?.coerceAtLeast(DEFAULT_DEVICE_POLL_INTERVAL_SECONDS)
                ?: DEFAULT_DEVICE_POLL_INTERVAL_SECONDS
            val expiresInMillis = (expiresInSeconds
                ?.coerceAtLeast(pollIntervalSeconds)
                ?: DEFAULT_DEVICE_EXPIRES_IN_SECONDS) * 1_000L
            val startedAtMillis = TraktPlatformClock.nowEpochMs()

            while (
                authOperationGeneration.isCurrent(generation) &&
                TraktPlatformClock.nowEpochMs() - startedAtMillis < expiresInMillis
            ) {
                delay(pollIntervalSeconds * 1_000L)
                if (!authOperationGeneration.isCurrent(generation)) return@launch
                val completed = pollDeviceToken(deviceCode, profileId, generation)
                if (completed) return@launch
            }

            authOperationGeneration.commitIfCurrent(generation) {
                if (currentProfileId == profileId) {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(
                        isLoading = false,
                        statusMessage = null,
                        errorMessage = localizedString(Res.string.trakt_device_code_expired),
                    )
                }
            }
        }
    }

    private suspend fun pollDeviceToken(
        deviceCode: String,
        profileId: Int,
        generation: Long,
    ): Boolean {
        val body = json.encodeToString(
            TraktDeviceTokenRequest(
                code = deviceCode,
                clientId = TraktConfig.CLIENT_ID,
            ),
        )

        val response = runCatching {
            httpPostJsonWithHeaders(
                url = "$AUTH_BASE_URL/oauth/device/token",
                body = body,
                headers = emptyMap(),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
        }.getOrNull() ?: return false

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response)
        }.getOrNull() ?: return false

        var installed = false
        val committed = authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId && ProfileRepository.activeProfileId == profileId) {
                installed = installNewAuthorization(profileId, parsed)
            }
        }
        if (!committed || currentProfileId != profileId) return false
        if (installed) refreshUserSettingsForGeneration(profileId, generation)
        // The device code was exchanged; stop polling even if local persistence failed.
        return authOperationGeneration.isCurrent(generation)
    }

    private suspend fun completeAuthorizationFromCallback(
        callbackUrl: String,
        profileId: Int,
        generation: Long,
    ) = authorizationMutex.withLock {
        if (!authOperationGeneration.isCurrent(generation) || currentProfileId != profileId) return@withLock

        // With no active browser transaction, unsolicited and duplicate deep links are no-ops.
        val expectedState = authState.pendingAuthorizationState
            ?.takeIf { it.isNotBlank() && !it.startsWith(DEVICE_CODE_PREFIX) }
            ?: return@withLock

        val callback = parseTraktAuthCallback(callbackUrl, TraktConfig.REDIRECT_URI)
        if (callback == TraktAuthCallback.NotTrakt || callback == TraktAuthCallback.Invalid) {
            return@withLock
        }

        val verifier = authState.pendingCodeVerifier?.takeIf { it.isNotBlank() }
        if (verifier == null ||
            isTraktAuthorizationExpired(
                authState.pendingAuthorizationStartedAtMillis,
                TraktPlatformClock.nowEpochMs(),
            )
        ) {
            authOperationGeneration.commitIfCurrent(generation) {
                if (currentProfileId == profileId) {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(
                        isLoading = false,
                        errorMessage = localizedString(Res.string.trakt_invalid_callback_state),
                    )
                }
            }
            return@withLock
        }

        val callbackState = when (callback) {
            is TraktAuthCallback.AuthorizationCode -> callback.state
            is TraktAuthCallback.AuthorizationDenied -> callback.state
            else -> return@withLock
        }
        if (!traktAuthorizationStateMatches(expectedState, callbackState)) {
            // A forged callback must not cancel a legitimate in-progress browser transaction.
            authOperationGeneration.commitIfCurrent(generation) {
                if (currentProfileId == profileId) {
                    publish(
                        isLoading = false,
                        errorMessage = localizedString(Res.string.trakt_invalid_callback_state),
                    )
                }
            }
            return@withLock
        }

        // Consume the state and verifier before exchange. This makes the callback one-shot.
        val consumed = authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId) {
                clearPendingAuthorization()
                persist(profileId)
                publish(
                    isLoading = callback is TraktAuthCallback.AuthorizationCode,
                    errorMessage = null,
                )
            }
        }
        if (!consumed || currentProfileId != profileId) return@withLock

        when (callback) {
            is TraktAuthCallback.AuthorizationCode ->
                exchangeAuthorizationCode(callback.code, verifier, profileId, generation)
            is TraktAuthCallback.AuthorizationDenied ->
                authOperationGeneration.commitIfCurrent(generation) {
                    if (currentProfileId == profileId) {
                        publish(
                            isLoading = false,
                            errorMessage = callback.description
                                ?: localizedString(Res.string.trakt_authorization_denied),
                        )
                    }
                }
            else -> Unit
        }
    }

    private suspend fun exchangeAuthorizationCode(
        code: String,
        codeVerifier: String,
        profileId: Int,
        generation: Long,
    ) {
        val body = json.encodeToString(
            TraktAuthorizationCodeRequest(
                code = code,
                clientId = TraktConfig.CLIENT_ID,
                codeVerifier = codeVerifier,
                redirectUri = TraktConfig.REDIRECT_URI,
            ),
        )

        val response = runCatching {
            httpPostJsonWithHeaders(
                url = "$AUTH_BASE_URL/oauth/token",
                body = body,
                headers = emptyMap(),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to exchange Trakt auth code: ${error.message}" }
        }.getOrNull()

        if (response == null) {
            authOperationGeneration.commitIfCurrent(generation) {
                if (currentProfileId == profileId) {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(isLoading = false, errorMessage = localizedString(Res.string.trakt_sign_in_complete_failed))
                }
            }
            return
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response)
        }.getOrNull()

        if (parsed == null) {
            authOperationGeneration.commitIfCurrent(generation) {
                if (currentProfileId == profileId) {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(isLoading = false, errorMessage = localizedString(Res.string.trakt_invalid_token_response))
                }
            }
            return
        }

        var installed = false
        val committed = authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId && ProfileRepository.activeProfileId == profileId) {
                installed = installNewAuthorization(profileId, parsed)
            }
        }
        if (committed && installed && currentProfileId == profileId) {
            refreshUserSettingsForGeneration(profileId, generation)
        }
    }

    /** Called under the exact auth-operation gate after a genuine token exchange. */
    @OptIn(ExperimentalUuidApi::class)
    private fun installNewAuthorization(profileId: Int, parsed: TraktTokenResponse): Boolean {
        val next = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
            username = null,
            userSlug = null,
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
            pendingCodeVerifier = null,
            libraryCacheBinding = Uuid.random().toString(),
        )
        val durable = next.isAuthenticated && runCatching {
            val encoded = persistAuthState(profileId, next)
            TraktAuthStorage.loadPayload(profileId) == encoded
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            log.w { "Unable to verify protected Trakt authorization persistence" }
            false
        }
        // Never allow an old read to publish after an uncertain token installation.
        libraryReadAccountRevision.replaceAuthorization()
        if (!durable) {
            authState = TraktAuthState()
            TraktLibraryRepository.onTraktAuthorizationReplaced(profileId, clearPersistedProjection = false)
            TraktSyncRepository.onTraktAuthorizationReplaced(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = localizedString(Res.string.trakt_sign_in_complete_failed),
            )
            return false
        }
        authState = next
        // Only remote library projection data is invalidated. The opaque durable binding
        // rejects old payloads after a restart even if asynchronous cache removal was lost.
        TraktLibraryRepository.onTraktAuthorizationReplaced(profileId, clearPersistedProjection = true)
        TraktSyncRepository.onTraktAuthorizationReplaced(profileId)
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_connected_status),
            errorMessage = null,
        )
        return true
    }

    private suspend fun disconnect(profileId: Int, generation: Long, token: String?) {
        if (!authOperationGeneration.isCurrent(generation) || currentProfileId != profileId) return
        authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId) publish(isLoading = true, errorMessage = null)
        }
        if (!token.isNullOrBlank() && hasRequiredCredentials()) {
            val body = json.encodeToString(
                TraktRevokeRequest(
                    token = token,
                    clientId = TraktConfig.CLIENT_ID,
                ),
            )
            runCatching {
                httpPostJsonWithHeaders(
                    url = "$AUTH_BASE_URL/oauth/revoke",
                    body = body,
                    headers = emptyMap(),
                )
            }.onFailure { error ->
                if (error is CancellationException) throw error
                log.w { "Failed to revoke Trakt token: ${error.message}" }
            }
        }

        authOperationGeneration.commitIfCurrent(generation) {
            if (currentProfileId == profileId) {
                authState = TraktAuthState()
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = localizedString(Res.string.trakt_disconnected_status),
                    errorMessage = null,
                )
            }
        }
    }

    private suspend fun refreshTokenIfNeeded(
        force: Boolean,
        profileId: Int = currentProfileId,
        expectedReadStamp: TraktLibraryReadStamp? = null,
    ): Boolean = refreshMutex.withLock {
        val admitted = authOperationGeneration.read { generation ->
            val stamp = libraryReadAccountRevision.stamp(generation, authState.libraryCacheBinding)
            val token = authState.refreshToken?.takeIf { it.isNotBlank() }
            if ((expectedReadStamp != null && stamp != expectedReadStamp) ||
                currentProfileId != profileId || !hasRequiredCredentials() || token == null
            ) null else Triple(stamp, token, !force && !isTokenExpiredOrExpiring(authState))
        } ?: return@withLock false
        val (stamp, refreshToken, stillValid) = admitted
        val generation = stamp.generation
        if (stillValid) return@withLock true

        fun currentCredential(): Boolean =
            libraryReadAccountRevision.stamp(generation, authState.libraryCacheBinding) == stamp &&
                currentProfileId == profileId && ProfileRepository.activeProfileId == profileId &&
                authState.refreshToken == refreshToken

        if (!authOperationGeneration.read { it == generation && currentCredential() }) return@withLock false

        val body = json.encodeToString(
            TraktRefreshTokenRequest(
                refreshToken = refreshToken,
                clientId = TraktConfig.CLIENT_ID,
                redirectUri = TraktConfig.REDIRECT_URI,
            ),
        )

        val response = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "$AUTH_BASE_URL/oauth/token",
                body = body,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                ),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Trakt token refresh transport failure: ${error.message}" }
        }.getOrNull() ?: return@withLock false

        if (!authOperationGeneration.read { it == generation && currentCredential() }) {
            return@withLock false
        }

        when (traktTokenRefreshResponseAction(response.status)) {
            TraktTokenRefreshResponseAction.INVALIDATE -> {
                log.w { "Trakt rejected the refresh token with HTTP 400; clearing local credentials" }
                authOperationGeneration.invalidateIfCurrent(generation, ::currentCredential) {
                    if (currentProfileId == profileId) {
                        authState = TraktAuthState()
                        persist(profileId)
                        publish(
                            isLoading = false,
                            statusMessage = null,
                            errorMessage = localizedString(Res.string.trakt_authorization_expired_reconnect),
                        )
                    }
                }
                return@withLock false
            }

            TraktTokenRefreshResponseAction.TRANSIENT_FAILURE -> {
                log.w { "Trakt token refresh failed with HTTP ${response.status}" }
                return@withLock false
            }

            TraktTokenRefreshResponseAction.ACCEPT -> Unit
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response.body)
        }.getOrNull() ?: return@withLock false

        var installed = false
        authOperationGeneration.commitIfCurrent(generation) {
            if (currentCredential()) {
                authState = authState.copy(
                    accessToken = parsed.accessToken,
                    refreshToken = parsed.refreshToken,
                    tokenType = parsed.tokenType,
                    createdAt = parsed.createdAt,
                    expiresIn = parsed.expiresIn,
                )
                persist(profileId)
                publish()
                installed = true
            }
        }
        installed
    }

    private fun loadFromDisk(profileId: Int) {
        var pendingDeviceCodeToResume: String? = null
        var generation = 0L
        authOperationGeneration.advance { nextGeneration ->
            generation = nextGeneration
            currentProfileId = profileId
            hasLoaded = true
            devicePollingJob?.cancel()
            devicePollingJob = null
            val payload = TraktAuthStorage.loadPayload(profileId).orEmpty().trim()
            authenticationMethod = readAuthenticationMethod(payload)
            authState = if (payload.isBlank()) {
                TraktAuthState()
            } else {
                runCatching { json.decodeFromString<TraktAuthState>(payload) }
                    .getOrElse {
                        log.w { "Failed to parse Trakt auth payload: ${it.message}" }
                        TraktAuthState()
                    }
            }
            pendingDeviceCodeToResume = pendingDeviceCode()
            val hasAnyBrowserTransactionData = pendingDeviceCodeToResume == null &&
                (authState.pendingAuthorizationState != null ||
                    authState.pendingAuthorizationStartedAtMillis != null ||
                    authState.pendingCodeVerifier != null)
            if (hasAnyBrowserTransactionData &&
                (authState.pendingAuthorizationState.isNullOrBlank() ||
                    authState.pendingCodeVerifier.isNullOrBlank() ||
                    isTraktAuthorizationExpired(
                        authState.pendingAuthorizationStartedAtMillis,
                        TraktPlatformClock.nowEpochMs(),
                    ))
            ) {
                clearPendingAuthorization()
                persist(profileId)
            }
            publish(statusMessage = null, errorMessage = null)
        }
        pendingDeviceCodeToResume?.let { deviceCode ->
            startDeviceTokenPolling(
                deviceCode = deviceCode,
                intervalSeconds = DEFAULT_DEVICE_POLL_INTERVAL_SECONDS,
                expiresInSeconds = DEFAULT_DEVICE_EXPIRES_IN_SECONDS,
                profileId = profileId,
                generation = generation,
            )
        }
    }

    private fun clearPendingAuthorization() {
        authState = authState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
            pendingCodeVerifier = null,
        )
    }

    private fun publish(
        isLoading: Boolean = _uiState.value.isLoading,
        statusMessage: String? = _uiState.value.statusMessage,
        errorMessage: String? = _uiState.value.errorMessage,
    ) {
        val tokenExpiresAtMillis = authState.createdAt
            ?.let { createdAtSeconds ->
                authState.expiresIn?.let { expiresInSeconds ->
                    (createdAtSeconds + expiresInSeconds) * 1_000L
                }
            }

        val mode = when {
            authState.isAuthenticated -> TraktConnectionMode.CONNECTED
            !authState.pendingAuthorizationState.isNullOrBlank() -> TraktConnectionMode.AWAITING_APPROVAL
            else -> TraktConnectionMode.DISCONNECTED
        }

        _isAuthenticated.value = authState.isAuthenticated
        _uiState.value = TraktAuthUiState(
            mode = mode,
            credentialsConfigured = hasRequiredCredentials(),
            isLoading = isLoading,
            username = authState.username,
            tokenExpiresAtMillis = tokenExpiresAtMillis,
            pendingAuthorizationStartedAtMillis = authState.pendingAuthorizationStartedAtMillis,
            statusMessage = statusMessage,
            errorMessage = errorMessage,
        )
    }

    private fun persist(profileId: Int = currentProfileId) {
        persistAuthState(profileId, authState)
    }

    private fun persistAuthState(profileId: Int, state: TraktAuthState): String {
        val authPayload = runCatching {
            val encodedState = json.encodeToString(state)
            val stateObject = json.parseToJsonElement(encodedState).jsonObject
            val merged = buildJsonObject {
                stateObject.forEach { (key, value) ->
                    put(key, value)
                }
                put(AUTH_METHOD_PAYLOAD_KEY, JsonPrimitive(authenticationMethod.storageValue))
            }
            merged.toString()
        }.getOrElse {
            log.w { "Failed to persist Trakt auth method: ${it.message}" }
            json.encodeToString(state)
        }
        TraktAuthStorage.savePayload(profileId, authPayload)
        return authPayload
    }

    private fun readAuthenticationMethod(payload: String): TraktAuthenticationMethod {
        if (payload.isBlank()) return TraktAuthenticationMethod.BROWSER_REDIRECT
        val value = runCatching {
            json.parseToJsonElement(payload)
                .jsonObject[AUTH_METHOD_PAYLOAD_KEY]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()
        return TraktAuthenticationMethod.fromStorageValue(value)
    }

    private fun pendingDeviceCode(): String? = pendingDeviceAuthorization()?.deviceCode

    private fun pendingDeviceAuthorization(): PendingDeviceAuthorization? {
        val pendingState = authState.pendingAuthorizationState
            ?.takeIf { it.startsWith(DEVICE_CODE_PREFIX) }
            ?.removePrefix(DEVICE_CODE_PREFIX)
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val parts = pendingState.split(DEVICE_CODE_SEPARATOR, limit = 2)
        val deviceCode = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val userCode = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        return PendingDeviceAuthorization(
            deviceCode = deviceCode,
            userCode = userCode,
        )
    }

    private fun buildPendingDeviceAuthorizationState(deviceCode: String, userCode: String): String =
        buildString {
            append(DEVICE_CODE_PREFIX)
            append(deviceCode)
            if (userCode.isNotBlank()) {
                append(DEVICE_CODE_SEPARATOR)
                append(userCode)
            }
        }

    private fun buildDeviceAuthorizationMessage(response: TraktDeviceCodeResponse): String {
        val verificationUrl = response.verificationUrl.takeIf { it.isNotBlank() } ?: ACTIVATE_URL
        return localizedString(
            Res.string.trakt_device_activation_instruction,
            verificationUrl,
            response.userCode,
        )
    }

    private fun isTokenExpiredOrExpiring(state: TraktAuthState): Boolean {
        val createdAt = state.createdAt ?: return true
        val expiresIn = state.expiresIn ?: return true
        val expiresAtSeconds = createdAt + expiresIn
        val nowSeconds = TraktPlatformClock.nowEpochMs() / 1_000L
        return nowSeconds >= (expiresAtSeconds - 60)
    }

    private fun localizedString(resource: StringResource): String = runBlocking { getString(resource) }

    private fun localizedString(resource: StringResource, vararg formatArgs: Any): String =
        runBlocking { getString(resource, *formatArgs) }
}

internal enum class TraktTokenRefreshResponseAction {
    ACCEPT,
    INVALIDATE,
    TRANSIENT_FAILURE,
}

internal fun traktTokenRefreshResponseAction(status: Int): TraktTokenRefreshResponseAction = when {
    status == 400 -> TraktTokenRefreshResponseAction.INVALIDATE
    status in 200..299 -> TraktTokenRefreshResponseAction.ACCEPT
    else -> TraktTokenRefreshResponseAction.TRANSIENT_FAILURE
}

private data class PendingDeviceAuthorization(
    val deviceCode: String,
    val userCode: String?,
)

internal enum class TraktAuthenticationMethod(
    val storageValue: String,
) {
    BROWSER_REDIRECT("browser_redirect"),
    DEVICE_CODE("device_code");

    companion object {
        fun fromStorageValue(value: String?): TraktAuthenticationMethod =
            entries.firstOrNull { it.storageValue == value } ?: BROWSER_REDIRECT
    }
}

@Serializable
private data class TraktDeviceCodeRequest(
    @SerialName("client_id") val clientId: String,
)

@Serializable
private data class TraktDeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_url") val verificationUrl: String,
    @SerialName("expires_in") val expiresIn: Int? = null,
    @SerialName("interval") val interval: Int? = null,
)

@Serializable
private data class TraktDeviceTokenRequest(
    @SerialName("code") val code: String,
    @SerialName("client_id") val clientId: String,
)

@Serializable
private data class TraktAuthorizationCodeRequest(
    @SerialName("code") val code: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("code_verifier") val codeVerifier: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("grant_type") val grantType: String = "authorization_code",
)

@Serializable
private data class TraktRefreshTokenRequest(
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("grant_type") val grantType: String = "refresh_token",
)

@Serializable
private data class TraktRevokeRequest(
    @SerialName("token") val token: String,
    @SerialName("client_id") val clientId: String,
)

@Serializable
private data class TraktTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
private data class TraktUserSettingsResponse(
    val user: TraktUserDto? = null,
)

@Serializable
private data class TraktUserDto(
    val username: String? = null,
    val ids: TraktUserIdsDto? = null,
)

@Serializable
private data class TraktUserIdsDto(
    val slug: String? = null,
)
