package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetaDetailsCachePolicyTest {
    private val preferredKey = "preferred-provider"
    private val fallbackSource = MetaDetailsSource.Addon("fallback-provider")
    private val preferredSource = MetaDetailsSource.Addon(preferredKey)
    private val backoffMs = 5 * 60_000L

    @Test
    fun fallbackCacheIsEligibleForRefreshWhenPreferredProviderIsInstalled() {
        assertTrue(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf(preferredKey, "fallback-provider"),
                lastAttempt = null,
                nowEpochMs = 10_000L,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun preferredProviderCacheIsNotRevalidated() {
        assertFalse(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = preferredSource,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = null,
                nowEpochMs = 10_000L,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun missingPreferredProviderDoesNotTriggerNetworkRetry() {
        assertFalse(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf("fallback-provider"),
                lastAttempt = null,
                nowEpochMs = 10_000L,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun repeatedPreferredProviderFailureIsSuppressedDuringBackoff() {
        assertFalse(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = PreferredProviderRefreshState(preferredKey, 10_000L),
                nowEpochMs = 10_000L + backoffMs - 1,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun preferredProviderCanBeRetriedAfterBackoffExpires() {
        assertTrue(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = PreferredProviderRefreshState(preferredKey, 10_000L),
                nowEpochMs = 10_000L + backoffMs,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun changingPreferredProviderDoesNotReuseAnotherProvidersBackoff() {
        assertTrue(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = "new-preferred-provider",
                cachedSource = fallbackSource,
                availableProviderKeys = setOf("new-preferred-provider"),
                lastAttempt = PreferredProviderRefreshState(preferredKey, 10_000L),
                nowEpochMs = 10_001L,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun clockRollbackDoesNotBypassPreferredProviderBackoff() {
        assertFalse(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = PreferredProviderRefreshState(preferredKey, 20_000L),
                nowEpochMs = 19_000L,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun nonAddonSourcesCanBeRevalidatedAgainstAnInstalledPreferredProvider() {
        assertTrue(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = MetaDetailsSource.Tmdb,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = null,
                nowEpochMs = 10_000L,
                retryBackoffMs = backoffMs,
            ),
        )
    }

    @Test
    fun requiredMetaScreenEnrichmentTakesPriorityOverPreferredProviderRetry() {
        assertFalse(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = null,
                nowEpochMs = 10_000L,
                retryBackoffMs = backoffMs,
                requiresMetaScreenEnrichment = true,
            ),
        )
    }

    @Test
    fun offlineDeviceDoesNotConsumePreferredProviderRetryWindow() {
        assertFalse(
            shouldRevalidatePreferredMetaProvider(
                preferredProviderKey = preferredKey,
                cachedSource = fallbackSource,
                availableProviderKeys = setOf(preferredKey),
                lastAttempt = null,
                nowEpochMs = 10_000L,
                retryBackoffMs = backoffMs,
                isOnline = false,
            ),
        )
    }

    @Test
    fun reconnectRevalidatesCachedDetailsWhenAProviderIsPinned() {
        assertTrue(
            shouldReloadMetaDetailsAfterReconnect(
                hasCachedMeta = true,
                hasPreferredMetaProvider = true,
            ),
        )
    }

    @Test
    fun reconnectDoesNotRefetchOrdinaryCachedDetails() {
        assertFalse(
            shouldReloadMetaDetailsAfterReconnect(
                hasCachedMeta = true,
                hasPreferredMetaProvider = false,
            ),
        )
    }

    @Test
    fun reconnectReloadsWhenThereIsNoCachedDetail() {
        assertTrue(
            shouldReloadMetaDetailsAfterReconnect(
                hasCachedMeta = false,
                hasPreferredMetaProvider = false,
            ),
        )
    }

    @Test
    fun providerSourceIdentityDistinguishesConfiguredInstances() {
        assertTrue(MetaDetailsSource.Addon("provider-one") != MetaDetailsSource.Addon("provider-two"))
    }
}
