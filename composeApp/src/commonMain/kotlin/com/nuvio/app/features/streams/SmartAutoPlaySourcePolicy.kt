package com.nuvio.app.features.streams

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.supports
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.usenet.UsenetRepository

/**
 * The initial automatic playback path can prepare these sources without a
 * manual external-app/YouTube action. Capture only non-secret capabilities for
 * the same search; actual resolution still owns and validates its live grant.
 */
internal class SmartAutoPlaySourcePolicy(
    activeResolverProviderId: String?,
    private val p2pEnabled: Boolean,
    private val usenetSupported: Boolean,
) {
    private val resolver = DebridProviders.byId(activeResolverProviderId)

    fun canPrepare(stream: StreamItem, debridEnabled: Boolean): Boolean {
        if (stream.playableDirectUrl != null || stream.serverTarget != null) return true
        if (stream.isUsenet) {
            return usenetSupported && !UsenetPlayback.isMarkedUnavailable(stream)
        }
        if (p2pEnabled && stream.needsLocalDebridResolve && stream.p2pInfoHash != null) return true
        if (!debridEnabled || !stream.isAddonDebridCandidate) return false
        val provider = resolver ?: return false
        return when {
            stream.isDirectDebridStream ->
                provider.supports(DebridProviderCapability.ClientResolve) &&
                    DebridProviders.byId(stream.clientResolve?.service)?.id == provider.id
            stream.needsLocalDebridResolve ->
                provider.supports(DebridProviderCapability.LocalTorrentResolve)
            else -> false
        }
    }

    companion object {
        fun capture(activeResolverProviderId: String?): SmartAutoPlaySourcePolicy =
            SmartAutoPlaySourcePolicy(
                activeResolverProviderId = activeResolverProviderId,
                p2pEnabled = AppFeaturePolicy.p2pEnabled,
                usenetSupported = UsenetRepository.isSupported,
            )
    }
}
