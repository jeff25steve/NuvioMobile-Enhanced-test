package com.nuvio.app.features.details

/**
 * Identifies the source that actually supplied a cached detail record.
 * Add-on identity is the non-secret, stable provider key derived from its transport URL.
 */
internal sealed interface MetaDetailsSource {
    data class Addon(val providerKey: String) : MetaDetailsSource
    data object Tmdb : MetaDetailsSource
    data object Server : MetaDetailsSource
    data object Offline : MetaDetailsSource
}

internal data class PreferredProviderRefreshState(
    val providerKey: String,
    val attemptedAtEpochMs: Long,
)

internal fun isPreferredMetaProviderRefreshBackoffActive(
    preferredProviderKey: String?,
    lastAttempt: PreferredProviderRefreshState?,
    nowEpochMs: Long,
    retryBackoffMs: Long,
): Boolean {
    val preferredKey = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty) ?: return false
    val previousAttempt = lastAttempt?.takeIf { it.providerKey == preferredKey } ?: return false
    if (nowEpochMs < previousAttempt.attemptedAtEpochMs) return true
    return nowEpochMs - previousAttempt.attemptedAtEpochMs < retryBackoffMs.coerceAtLeast(0L)
}

internal fun shouldRevalidatePreferredMetaProvider(
    preferredProviderKey: String?,
    cachedSource: MetaDetailsSource,
    availableProviderKeys: Set<String>,
    lastAttempt: PreferredProviderRefreshState?,
    nowEpochMs: Long,
    retryBackoffMs: Long,
    isOnline: Boolean = true,
    requiresMetaScreenEnrichment: Boolean = false,
): Boolean {
    val preferredKey = preferredProviderKey?.trim()?.takeIf(String::isNotEmpty) ?: return false
    if (!isOnline || requiresMetaScreenEnrichment) return false
    if ((cachedSource as? MetaDetailsSource.Addon)?.providerKey == preferredKey) return false
    if (preferredKey !in availableProviderKeys) return false
    return !isPreferredMetaProviderRefreshBackoffActive(
        preferredProviderKey = preferredKey,
        lastAttempt = lastAttempt,
        nowEpochMs = nowEpochMs,
        retryBackoffMs = retryBackoffMs,
    )
}

/**
 * Restores preferred-provider metadata validation after connectivity returns,
 * without forcing ordinary cached detail pages to make another request.
 */
internal fun shouldReloadMetaDetailsAfterReconnect(
    hasCachedMeta: Boolean,
    hasPreferredMetaProvider: Boolean,
): Boolean = !hasCachedMeta || hasPreferredMetaProvider
