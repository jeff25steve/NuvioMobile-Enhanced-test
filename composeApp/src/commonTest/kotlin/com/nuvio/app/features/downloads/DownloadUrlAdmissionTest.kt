package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadUrlAdmissionTest {
    @Test
    fun rejectsUnsupportedPathEvenWithFragmentQueryOrMixedCase() {
        assertFalse("https://fixture.invalid/master.m3u8#fragment".isSupportedDownloadUrl())
        assertFalse("https://fixture.invalid/file.mpd?token=foo#fragment".isSupportedDownloadUrl())
        assertFalse("https://fixture.invalid/file.torrent#fragment".isSupportedDownloadUrl())
        assertFalse("HTTPS://fixture.invalid/master.M3U8?token=x".isSupportedDownloadUrl())
        assertFalse("magnet:?xt=fixture".isSupportedDownloadUrl())
        assertFalse("ftp://fixture.invalid/movie.mp4".isSupportedDownloadUrl())
    }

    @Test
    fun queryAndFragmentTextDoNotDefineTheDownloadFormat() {
        assertTrue("https://fixture.invalid/movie.mp4?next=abc.m3u8?value".isSupportedDownloadUrl())
        assertTrue("https://fixture.invalid/movie.mp4#subtitle.mpd".isSupportedDownloadUrl())
        assertTrue("https://fixture.m3u8".isSupportedDownloadUrl())
        assertTrue(" HTTPS://fixture.invalid/movie.MKV?token=x ".isSupportedDownloadUrl())
    }
}
