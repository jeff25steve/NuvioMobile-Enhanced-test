package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExternalPlayerDiscoveryTest {
    @Test
    fun excludesOwnPackageAndBlankPackageNames() {
        val players = externalPlayerApps(
            ownPackage = "com.nuvio.media",
            candidates = listOf(
                VideoPlayerCandidate("com.nuvio.media", "Nuvio"),
                VideoPlayerCandidate("", "Missing package"),
                VideoPlayerCandidate("org.videolan.vlc", "VLC"),
            ),
        )

        assertEquals(listOf(ExternalPlayerApp("pkg:org.videolan.vlc", "VLC")), players)
    }

    @Test
    fun deduplicatesActivitiesByPackageAndSortsByDisplayName() {
        val players = externalPlayerApps(
            ownPackage = "com.nuvio.media",
            candidates = listOf(
                VideoPlayerCandidate("org.example.z", "Zeta Player"),
                VideoPlayerCandidate("org.videolan.vlc", "VLC"),
                VideoPlayerCandidate("org.videolan.vlc", "VLC Activity Two"),
                VideoPlayerCandidate("org.example.a", "alpha player"),
            ),
        )

        assertEquals(
            listOf(
                ExternalPlayerApp("pkg:org.example.a", "alpha player"),
                ExternalPlayerApp("pkg:org.videolan.vlc", "VLC"),
                ExternalPlayerApp("pkg:org.example.z", "Zeta Player"),
            ),
            players,
        )
    }

    @Test
    fun blankLabelFallsBackToPackageName() {
        val players = externalPlayerApps(
            ownPackage = "com.nuvio.media",
            candidates = listOf(VideoPlayerCandidate("org.example.player", "  ")),
        )

        assertEquals(
            listOf(ExternalPlayerApp("pkg:org.example.player", "org.example.player")),
            players,
        )
    }

    @Test
    fun onlyWellFormedPackagePlayerIdsAreTargeted() {
        assertEquals("org.videolan.vlc", externalPlayerPackageName("pkg:org.videolan.vlc"))
        assertNull(externalPlayerPackageName(null))
        assertNull(externalPlayerPackageName("android_system"))
        assertNull(externalPlayerPackageName("pkg:"))
        assertNull(externalPlayerPackageName("pkg:   "))
        assertNull(externalPlayerPackageName("pkg:bad package"))
    }

    @Test
    fun hlsMimeFallbackSupportsCanonicalAndLegacyAliases() {
        assertEquals(
            "application/vnd.apple.mpegurl",
            externalPlayerAlternateMimeType("application/x-mpegurl"),
        )
        assertEquals(
            "application/x-mpegurl",
            externalPlayerAlternateMimeType("application/vnd.apple.mpegurl"),
        )
        assertNull(externalPlayerAlternateMimeType("video/mp4"))
    }

    @Test
    fun hlsAndDashMimeTypesAreLowercaseAndQuerySafe() {
        assertEquals("application/x-mpegurl", externalVideoMimeType("https://cdn.example/show.M3U8?token=abc"))
        assertEquals("application/dash+xml", externalVideoMimeType("https://cdn.example/show.MPD#segment"))
        assertEquals("video/x-matroska", externalVideoMimeType("https://cdn.example/movie.MKV"))
        assertEquals("video/*", externalVideoMimeType("https://cdn.example/watch?id=123"))
    }
}
