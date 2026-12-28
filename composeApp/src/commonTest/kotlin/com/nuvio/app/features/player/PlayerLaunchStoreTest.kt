package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamLaunch
import com.nuvio.app.features.streams.StreamLaunchStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertFalse

class PlayerLaunchStoreTest {

    @Test
    fun storesAndRemovesLaunchesById() {
        val launch = testLaunch()

        val launchId = PlayerLaunchStore.put(launch)

        assertEquals(launch, PlayerLaunchStore.get(launchId))

        PlayerLaunchStore.remove(launchId)

        assertNull(PlayerLaunchStore.get(launchId))
    }

    @Test
    fun retainsChannelSpecificDrmConfigurationInLaunchPayload() {
        val drm = PlaybackDrm(
            scheme = PlaybackDrmScheme.Widevine,
            licenseUrl = "https://license.example.com/widevine",
            licenseHeaders = mapOf("Authorization" to "Bearer launch-secret"),
        )
        val launchId = PlayerLaunchStore.put(testLaunch().copy(playbackDrm = drm))

        assertEquals(drm, PlayerLaunchStore.get(launchId)?.playbackDrm)

        PlayerLaunchStore.remove(launchId)
    }

    @Test
    fun updatesOnlyStoredLaunches() {
        val launchId = PlayerLaunchStore.put(testLaunch())

        PlayerLaunchStore.update(launchId) { it.copy(initialPositionMs = 442_000L) }

        assertEquals(442_000L, PlayerLaunchStore.get(launchId)?.initialPositionMs)

        PlayerLaunchStore.remove(launchId)
        PlayerLaunchStore.update(launchId) { it.copy(initialPositionMs = 1L) }

        assertNull(PlayerLaunchStore.get(launchId))
    }

    @Test
    fun diskCacheOwnerRemainsBoundToStoredPayloadAcrossReclaimAndUpdate() {
        var current = true
        val owner = PlayerDiskCacheOwner("account", "backend", 1, "record", 7L) { current }
        val launch = testLaunch()
        val launchId = PlayerLaunchStore.putWithDiskCacheOwner(launch, owner)
        try {
            val remembered = assertNotNull(PlayerLaunchStore.getWithDiskCacheOwner(launchId))
            assertSame(launch, remembered.launch)
            assertSame(owner, remembered.diskCacheOwner)
            PlayerLaunchStore.markExited(launchId)
            assertSame(owner, PlayerLaunchStore.getWithDiskCacheOwner(launchId)?.diskCacheOwner)
            PlayerLaunchStore.update(launchId) { it.copy(initialPositionMs = 321L) }
            val updated = assertNotNull(PlayerLaunchStore.getWithDiskCacheOwner(launchId))
            assertEquals(321L, updated.launch.initialPositionMs)
            assertSame(owner, updated.diskCacheOwner)

            current = false
            assertFalse(remembered.diskCacheOwner!!.isCurrent())
            PlayerLaunchStore.update(launchId) { it.copy(profileId = 2) }
            assertNull(PlayerLaunchStore.getWithDiskCacheOwner(launchId)?.diskCacheOwner)
        } finally {
            PlayerLaunchStore.remove(launchId)
        }
    }

    @Test
    fun oldLaunchCallbacksCannotTouchNewOwnerAfterStoreClear() {
        PlayerLaunchStore.clear()
        var oldCurrent = true
        val oldOwner = PlayerDiskCacheOwner("old-account", "backend", 1, "old-record", 1L) { oldCurrent }
        val newOwner = PlayerDiskCacheOwner("new-account", "backend", 1, "new-record", 2L) { true }
        try {
            val oldId = PlayerLaunchStore.putWithDiskCacheOwner(testLaunch(), oldOwner)
            val remembered = assertNotNull(PlayerLaunchStore.getWithDiskCacheOwner(oldId))
            oldCurrent = false
            PlayerLaunchStore.clear()
            val newId = PlayerLaunchStore.putWithDiskCacheOwner(testLaunch().copy(title = "Other"), newOwner)
            assertNotEquals(oldId, newId)
            assertSame(oldOwner, remembered.diskCacheOwner)
            assertFalse(remembered.diskCacheOwner!!.isCurrent())
            PlayerLaunchStore.update(oldId) { testLaunch() }
            PlayerLaunchStore.markExited(oldId)
            PlayerLaunchStore.remove(oldId)
            assertNull(PlayerLaunchStore.getWithDiskCacheOwner(oldId))
            val current = assertNotNull(PlayerLaunchStore.getWithDiskCacheOwner(newId))
            assertEquals("Other", current.launch.title)
            assertSame(newOwner, current.diskCacheOwner)
        } finally {
            PlayerLaunchStore.clear()
        }
    }

    @Test
    fun updateComputedOutsideStoreCannotResurrectClearedLaunch() {
        val oldOwner = PlayerDiskCacheOwner("old-account", "backend", 1, "old-record", 1L) { false }
        val newOwner = PlayerDiskCacheOwner("new-account", "backend", 1, "new-record", 2L) { true }
        PlayerLaunchStore.clear()
        try {
            val oldId = PlayerLaunchStore.putWithDiskCacheOwner(testLaunch(), oldOwner)
            var replacementId: Long? = null
            PlayerLaunchStore.update(oldId) { previous ->
                // Simulate account cleanup/new launch while an outgoing transform is computed.
                PlayerLaunchStore.clear()
                replacementId = PlayerLaunchStore.putWithDiskCacheOwner(previous.copy(title = "Other"), newOwner)
                previous.copy(title = "Stale")
            }
            assertNull(PlayerLaunchStore.getWithDiskCacheOwner(oldId))
            val replacement = assertNotNull(PlayerLaunchStore.getWithDiskCacheOwner(assertNotNull(replacementId)))
            assertEquals("Other", replacement.launch.title)
            assertSame(newOwner, replacement.diskCacheOwner)
        } finally {
            PlayerLaunchStore.clear()
        }
    }

    @Test
    fun lateSourcePreparationKeepsOriginalStreamOwnerAfterSameProfileReplacement() {
        var oldCurrent = true
        val oldOwner = PlayerDiskCacheOwner("old-account", "backend", 1, "old-record", 1L) { oldCurrent }
        val newOwner = PlayerDiskCacheOwner("new-account", "backend", 1, "new-record", 2L) { true }
        val stream = StreamLaunch(profileId = 1, type = "movie", videoId = "synthetic", title = "Title")
        StreamLaunchStore.clear()
        PlayerLaunchStore.clear()
        try {
            val streamId = StreamLaunchStore.putWithDiskCacheOwner(stream, oldOwner)
            val requested = assertNotNull(StreamLaunchStore.getWithDiskCacheOwner(streamId))
            oldCurrent = false
            StreamLaunchStore.clear()
            val replacementId = StreamLaunchStore.putWithDiskCacheOwner(stream.copy(title = "Other"), newOwner)
            assertNotEquals(streamId, replacementId)
            StreamLaunchStore.remove(streamId)
            assertSame(newOwner, StreamLaunchStore.getWithDiskCacheOwner(replacementId)?.diskCacheOwner)

            // This is the original StreamDestination's late prepared source, not a new account request.
            val latePlayerId = PlayerLaunchStore.putWithDiskCacheOwner(testLaunch(), requested.diskCacheOwner)
            val late = assertNotNull(PlayerLaunchStore.getWithDiskCacheOwner(latePlayerId))
            assertSame(oldOwner, late.diskCacheOwner)
            assertFalse(late.diskCacheOwner!!.isCurrent())

            val unownedId = PlayerLaunchStore.put(testLaunch())
            assertNull(PlayerLaunchStore.getWithDiskCacheOwner(unownedId)?.diskCacheOwner)
        } finally {
            StreamLaunchStore.clear()
            PlayerLaunchStore.clear()
        }
    }

    private fun testLaunch() = PlayerLaunch(
        profileId = 1,
        title = "Title",
        sourceUrl = "https://example.com/video.m3u8?token=a/b:c",
        externalSubtitles = emptyList(),
        streamTitle = "Source",
        providerName = "Provider",
        parentMetaId = "tt1234567",
        parentMetaType = "movie",
    )
}
