package com.nuvio.app.features.streams

import com.nuvio.app.features.usenet.USENET_BADGE_STYLE_LABEL
import com.nuvio.app.features.usenet.USENET_BADGE_UNAVAILABLE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SmartAutoPlayExecutionTest {
    private val device = SmartDeviceProfile(
        SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
        onWifi = true,
        memoryMb = 8192,
    )
    private val policy = SmartAutoPlaySourcePolicy("premiumize", p2pEnabled = false, usenetSupported = false)
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    private fun rankInitial(rows: List<StreamItem>, bestOnly: Boolean = false) =
        SmartStreamRanking.rankForAutoPlay(
            rows, SmartStreamSettings(), device, debridEnabled = true, isEpisode = false,
            bestOnly = bestOnly, sourcePolicy = policy,
        )

    @Test
    fun manualOnlyUnknownCandidatesCannotEraseAPlayableUncachedFallback() {
        val fallback = StreamItem(name = "1080p", url = "https://synthetic.invalid/media",
            addonName = "A", addonId = "addon:a",
            debridCacheStatus = StreamDebridCacheStatus("premiumize", "Premiumize", StreamDebridCacheState.NOT_CACHED))
        val external = StreamItem(name = "4K HDR", externalUrl = "https://synthetic.invalid/watch", addonName = "A", addonId = "addon:a")
        val youtube = StreamItem(name = "4K", ytId = "synthetic-video", addonName = "A", addonId = "addon:a")
        assertTrue(external.isSelectableForPlayback(true))
        assertTrue(youtube.isSelectableForPlayback(true))
        assertEquals(listOf(fallback), rankInitial(listOf(fallback, external, youtube)).ranked.map { it.stream })
        assertEquals(fallback, rankInitial(listOf(fallback, external, youtube), true).ranked.single().stream)

        // The user-triggered Smart recommendation can still offer manually resolvable/openable rows.
        val manualState = StreamsUiState(groups = listOf(AddonStreamGroup("A", "addon:a", listOf(external, youtube))))
        assertNotNull(SmartStreamRanking.compute(manualState, manualState, SmartStreamSettings(), device,
            debridEnabled = true, isEpisode = false).best)

        // Unowned existing ranking callers retain their preceding explicit policy until
        // their actual preparation path supplies its own capabilities.
        val legacy = SmartStreamRanking.rankForAutoPlay(listOf(fallback, external, youtube),
            SmartStreamSettings(), device, debridEnabled = true, isEpisode = false)
        assertEquals(setOf(external, youtube), legacy.ranked.map { it.stream }.toSet())
    }

    @Test
    fun unresolvedDirectDebridMustMatchTheCapturedResolverButAResolvedUrlRemainsPlayable() {
        val incompatible = StreamItem(name = "4K", addonName = "A", addonId = "addon:a",
            clientResolve = StreamClientResolve(type = "debrid", service = "torbox", isCached = true))
        val compatible = incompatible.copy(name = "1080p", clientResolve = incompatible.clientResolve?.copy(service = " Premiumize "))
        val resolved = incompatible.copy(url = "https://synthetic.invalid/resolved")
        assertFalse(policy.canPrepare(incompatible, true))
        assertTrue(policy.canPrepare(compatible, true))
        assertTrue(policy.canPrepare(resolved, true))
        assertFalse(policy.canPrepare(compatible, false))
        assertFalse(SmartAutoPlaySourcePolicy(null, false, false).canPrepare(compatible, true))
        assertEquals(listOf(compatible), rankInitial(listOf(incompatible, compatible)).ranked.map { it.stream })
    }

    @Test
    fun localTorrentP2pAndUsenetRemainBoundToActualCapabilities() {
        val torrent = StreamItem(name = "1080p", infoHash = hash, addonName = "A", addonId = "addon:a")
        assertTrue(policy.canPrepare(torrent, true))
        assertFalse(policy.canPrepare(torrent, false))
        assertFalse(SmartAutoPlaySourcePolicy("realdebrid", false, false).canPrepare(torrent, true))
        assertTrue(SmartAutoPlaySourcePolicy(null, true, false).canPrepare(torrent, false))
        assertFalse(SmartAutoPlaySourcePolicy(null, false, false).canPrepare(torrent, false))
        val nzb = StreamItem(name = "1080p", nzbUrl = "https://synthetic.invalid/release.nzb", addonName = "Usenet", addonId = "usenet")
        val supported = SmartAutoPlaySourcePolicy(null, false, true)
        assertFalse(policy.canPrepare(nzb, true))
        assertTrue(supported.canPrepare(nzb, false))
        assertFalse(supported.canPrepare(nzb.copy(badges = listOf(
            StreamBadge(name = USENET_BADGE_UNAVAILABLE, tagStyle = USENET_BADGE_STYLE_LABEL),
        )), false))
    }

    @Test
    fun preferredEpisodeMatchSkipsImpossibleFirstProviderRatherThanSettlingTheWrongSource() {
        val incompatible = StreamItem(name = "4K", infoHash = hash, addonName = "A", addonId = "addon:a",
            behaviorHints = StreamBehaviorHints(bingeGroup = "match"),
            clientResolve = StreamClientResolve(type = "debrid", service = "torbox", isCached = true))
        val compatible = incompatible.copy(name = "1080p", url = "https://synthetic.invalid/playable")
        val groups = listOf(AddonStreamGroup("A", "addon:a", listOf(incompatible, compatible)))
        assertEquals(incompatible, groups.preferredEpisodeStream("match", null, hash))
        assertEquals(compatible, groups.preferredEpisodeStream("match", null, hash) { policy.canPrepare(it, true) })
    }
}
