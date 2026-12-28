package com.nuvio.app.features.player

import com.nuvio.app.features.streams.SmartDeviceProfile
import com.nuvio.app.features.streams.SmartScreenInfo
import com.nuvio.app.features.streams.SmartStreamRanking
import com.nuvio.app.features.streams.SmartStreamSettings
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamClientResolve
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RuntimeSourceReplacementTest {
    private val failedUrl = "https://synthetic.invalid/failed"
    private val stream = StreamItem(name = "4K HDR", addonName = "Test", addonId = "addon:test")
    private val replacement = stream.copy(name = "1080p", url = "https://synthetic.invalid/replacement")
    private val device = SmartDeviceProfile(
        SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
        onWifi = true,
        memoryMb = 8192,
    )

    @Test
    fun onlyCandidatesTheRuntimeCanPrepareReachAutomaticRanking() {
        val failed = stream.copy(url = failedUrl, behaviorHints = StreamBehaviorHints(videoHash = "old-hash"))
        val duplicate = stream.copy(url = "  $failedUrl  ", behaviorHints = StreamBehaviorHints(videoHash = "different-hash"))
        // Metadata identity alone cannot rule out retrying the exact failed media URL.
        assertNotEquals(failed.playerSourceIdentityKey(), duplicate.playerSourceIdentityKey())
        val rows = listOf(
            duplicate,
            stream.copy(externalUrl = "https://synthetic.invalid/external"),
            stream.copy(ytId = "test-video"),
            stream.copy(nzbUrl = "https://synthetic.invalid/release.nzb"),
            stream.copy(infoHash = "0123456789abcdef0123456789abcdef01234567"),
            replacement,
        )
        val eligible = rows.filter { it.canProduceRuntimeReplacement(failedUrl) { false } }
        assertEquals(listOf(replacement), eligible)
        assertEquals(replacement, SmartStreamRanking.rankForAutoPlay(
            eligible, SmartStreamSettings(), device, debridEnabled = false, isEpisode = false, bestOnly = true,
        ).ranked.single().stream)
        assertEquals(replacement, StreamAutoPlaySelector.evaluateAutoPlayStream(
            eligible, StreamAutoPlayMode.FIRST_STREAM, "", StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Test"), selectedAddons = emptySet(), selectedPlugins = emptySet(),
            debridEnabled = false,
        ).readyStreams.single())
    }

    @Test
    fun alreadyDirectUrlsDoNotNeedResolverAdmissionAndExactFailedUrlCannotRetry() {
        var admissions = 0
        val resolver: (StreamItem) -> Boolean = { admissions++; true }
        assertTrue(replacement.canProduceRuntimeReplacement(failedUrl, resolver))
        assertFalse(stream.copy(url = failedUrl).canProduceRuntimeReplacement(failedUrl, resolver))
        assertFalse(stream.copy(externalUrl = "https://synthetic.invalid/external").canProduceRuntimeReplacement(failedUrl, resolver))
        assertFalse(stream.copy(ytId = "test-video").canProduceRuntimeReplacement(failedUrl, resolver))
        assertFalse(stream.copy(nzbUrl = "https://synthetic.invalid/release.nzb").canProduceRuntimeReplacement(failedUrl, resolver))
        assertEquals(0, admissions)
    }

    @Test
    fun unresolvedLinksUseResolverDecisionRatherThanAssumingAllDebridIsSupported() {
        val torbox = stream.copy(clientResolve = StreamClientResolve(type = "debrid", service = "torbox", isCached = true))
        val premiumize = torbox.copy(clientResolve = torbox.clientResolve?.copy(service = "premiumize"))
        val local = stream.copy(infoHash = "0123456789abcdef0123456789abcdef01234567")
        val admission: (StreamItem) -> Boolean = { it == premiumize || it == local }
        assertFalse(torbox.canProduceRuntimeReplacement(failedUrl, admission))
        assertTrue(premiumize.canProduceRuntimeReplacement(failedUrl, admission))
        assertTrue(local.canProduceRuntimeReplacement(failedUrl, admission))
        assertFalse(local.canProduceRuntimeReplacement(failedUrl) { false })
    }
}
