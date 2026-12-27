package com.nuvio.app.core.auth

import com.nuvio.app.core.network.ServerConfiguration

/** Local cached-profile context only. This never authorizes a remote Supabase operation. */
internal data class CachedLocalAuthIdentity(
    val accountId: String,
    val authState: AuthState,
    val sdkUserId: String?,
    val generation: Long,
    val stateRevision: Long,
    val sdkRevision: Long,
    val configuration: ServerConfiguration,
) {
    override fun toString(): String = "CachedLocalAuthIdentity"
}

internal fun captureCachedLocalAuthIdentity(
    cachedAccountId: String?,
    state: AuthState,
    sdkUserId: String?,
    generation: Long,
    stateRevision: Long,
    sdkRevision: Long,
    configuration: ServerConfiguration,
): CachedLocalAuthIdentity? {
    val accountId = cachedAccountId?.takeIf { it.isNotBlank() } ?: return null
    if (state !is AuthState.Loading && state !is AuthState.Unauthenticated) return null
    if (sdkUserId != null && sdkUserId != accountId) return null
    return CachedLocalAuthIdentity(
        accountId, state, sdkUserId, generation, stateRevision, sdkRevision, configuration,
    )
}
