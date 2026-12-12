package com.nuvio.app.features.livetv

import com.nuvio.app.features.player.PlaybackDrm
import com.nuvio.app.features.player.PlaybackDrmScheme
import com.nuvio.app.features.player.clearKeyLicenseJson
import com.nuvio.app.features.player.mpvDemuxerLavfOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LiveTvM3uDrmTest {
    private val kid = "0123456789abcdef0123456789abcdef"
    private val key = "fedcba9876543210fedcba9876543210"

    @Test
    fun clearKeyFromKodiPropIsAttachedToTheChannel() {
        val channels = parseM3uPlaylist(
            """
            #EXTM3U
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=${kid.uppercase()}:$key
            #EXTINF:-1,Channel One
            https://example.com/one/index.mpd
            #EXTINF:-1,Channel Two
            https://example.com/two/index.mpd
            """.trimIndent(),
        )
        val drm = channels[0].drm
        assertEquals(PlaybackDrmScheme.ClearKey, drm?.scheme)
        assertEquals(mapOf(kid to key), drm?.clearKeys)
        assertNull(channels[1].drm)
    }

    @Test
    fun widevineLicenseUrlKeepsItsHeaders() {
        val channels = parseM3uPlaylist(
            """
            #EXTINF:-1,Channel
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://license.example.com/wv|User-Agent=Test
            https://example.com/index.mpd
            """.trimIndent(),
        )
        val drm = channels.single().drm
        assertEquals(PlaybackDrmScheme.Widevine, drm?.scheme)
        assertEquals("https://license.example.com/wv", drm?.licenseUrl)
        assertEquals("Test", drm?.licenseHeaders?.get("User-Agent"))
    }

    @Test
    fun legacyDrmPropertyAndJsonKeysAreRead() {
        val legacy = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.drm_legacy=org.w3.clearkey|$kid:$key
            #EXTINF:-1,Channel
            https://example.com/index.mpd
            """.trimIndent(),
        ).single().drm
        assertEquals(mapOf(kid to key), legacy?.clearKeys)

        val json = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key={"keys":[{"kty":"oct","kid":"ASNFZ4mrze8BI0VniavN7w","k":"_ty6mHZUMhD-3LqYdlQyEA"}]}
            #EXTINF:-1,Channel
            https://example.com/index.mpd
            """.trimIndent(),
        ).single().drm
        assertEquals(mapOf(kid to key), json?.clearKeys)
    }

    @Test
    fun sameStreamUrlWithDifferentDrmConfigurationsKeepsBothChannels() {
        val channels = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=org.w3.clearkey
            #KODIPROP:inputstream.adaptive.license_key=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100
            #EXTINF:-1,Local ClearKey
            https://example.com/live.mpd
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://license.example.com/widevine
            #EXTINF:-1,Widevine
            https://example.com/live.mpd
            """.trimIndent(),
        )

        assertEquals(2, channels.size)
        assertEquals(PlaybackDrmScheme.ClearKey, channels[0].drm?.scheme)
        assertEquals(PlaybackDrmScheme.Widevine, channels[1].drm?.scheme)
    }

    @Test
    fun aggregationKeepsSameUrlChannelsWhenTheirDrmConfigurationDiffers() {
        val channels = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100
            #EXTINF:-1,Local ClearKey
            https://example.com/live.mpd
            """.trimIndent(),
        ) + parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://license.example.com/widevine
            #EXTINF:-1,Widevine
            https://example.com/live.mpd
            """.trimIndent(),
        )

        val aggregated = distinctLiveTvChannels(channels)
        assertEquals(2, aggregated.size)
        assertEquals(PlaybackDrmScheme.ClearKey, aggregated[0].drm?.scheme)
        assertEquals(PlaybackDrmScheme.Widevine, aggregated[1].drm?.scheme)
    }

    @Test
    fun identicalStreamUrlsWithDifferentDrmHaveDistinctStableChannelIds() {
        val playlist = LiveTvPlaylist(
            id = "playlist-main",
            name = "Main",
            type = LiveTvPlaylistType.Url,
            source = "https://example.com/playlist.m3u",
        )
        val clearKey = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100
            #EXTINF:-1,Channel
            https://example.com/live.mpd
            """.trimIndent(),
            playlist = playlist,
        ).single()
        val widevine = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://license.example.com/widevine
            #EXTINF:-1,Channel
            https://example.com/live.mpd
            """.trimIndent(),
            playlist = playlist,
        ).single()

        assertEquals(clearKey.streamUrl, widevine.streamUrl)
        assertNotEquals(clearKey.id, widevine.id)
        assertFalse(clearKey.id.contains("ffeeddccbbaa9988"))
        assertFalse(widevine.id.contains("license.example.com"))
    }

    @Test
    fun liveTvModelDebugStringsDoNotExposeCredentialsOrSignedUrls() {
        val secretValues = listOf(
            "stream-token",
            "stream-cookie",
            "license-token",
            "license-secret",
            "stalker-password",
            "xtream-password",
            "playlist-token",
            "epg-token",
        )
        val channel = LiveTvChannel(
            id = "live:safe-id",
            name = "Protected channel",
            streamUrl = "https://stream.example.com/live.mpd?token=stream-token",
            headers = mapOf("Cookie" to "session=stream-cookie"),
            drm = PlaybackDrm(
                scheme = PlaybackDrmScheme.Widevine,
                licenseUrl = "https://license.example.com/widevine?token=license-token",
                licenseHeaders = mapOf("Authorization" to "Bearer license-secret"),
            ),
        )
        val playlist = LiveTvPlaylist(
            id = "playlist",
            name = "Playlist",
            type = LiveTvPlaylistType.Url,
            source = "https://playlist.example.com/list.m3u?token=playlist-token",
        )
        val epg = LiveTvEpgSource(
            id = "epg",
            name = "EPG",
            url = "https://epg.example.com/guide.xml?token=epg-token",
        )
        val stalker = LiveTvStalkerSettings(
            portalUrl = "https://stalker.example.com/c/",
            macAddress = "00:11:22:33:44:55",
            username = "stalker-user",
            password = "stalker-password",
        )
        val xtream = LiveTvXtreamSettings(
            serverUrl = "https://xtream.example.com",
            username = "xtream-user",
            password = "xtream-password",
        )
        val debug = listOf(channel, playlist, epg, stalker, xtream, LiveTvUiState(channels = listOf(channel))).joinToString()

        secretValues.forEach { secret -> assertFalse(debug.contains(secret), "Debug string exposed $secret") }
        assertTrue(debug.contains("hasStreamUrl=true"))
        assertTrue(debug.contains("hasSource=true"))
        assertTrue(debug.contains("hasPassword=true"))
    }

    @Test
    fun drmDebugStringNeverIncludesLicenseUrlsKeysOrHeaderValues() {
        val drm = parseM3uPlaylist(
            """
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://license.example.com/private?token=license-secret|Authorization=Bearer%20private-secret
            #EXTINF:-1,Channel
            https://example.com/index.mpd
            """.trimIndent(),
        ).single().drm

        val debug = drm.toString()
        assertTrue(debug.contains("licenseConfigured=true"))
        assertFalse(debug.contains("license.example.com"))
        assertFalse(debug.contains("license-secret"))
        assertFalse(debug.contains("Bearer"))
        assertFalse(debug.contains("private-secret"))
    }

    @Test
    fun mpvOptionsAndClearKeyResponseAreBuiltFromTheKeys() {
        val single = parseM3uPlaylist(
            "#KODIPROP:inputstream.adaptive.license_key=$kid:$key\n#EXTINF:-1,A\nhttps://example.com/a.mpd",
        ).single().drm
        assertTrue(single.mpvDemuxerLavfOptions().endsWith(",cenc_decryption_key=$key"))
        assertEquals(
            "{\"keys\":[{\"kty\":\"oct\",\"kid\":\"ASNFZ4mrze8BI0VniavN7w\",\"k\":\"_ty6mHZUMhD-3LqYdlQyEA\"}],\"type\":\"temporary\"}",
            single!!.clearKeyLicenseJson(),
        )

        val otherKid = "11111111111111111111111111111111"
        val double = parseM3uPlaylist(
            "#KODIPROP:inputstream.adaptive.license_key=$kid:$key,$otherKid:$key\n#EXTINF:-1,A\nhttps://example.com/a.mpd",
        ).single().drm
        assertTrue(double.mpvDemuxerLavfOptions().endsWith(",cenc_decryption_keys=[$kid=$key:$otherKid=$key]"))
    }
}
