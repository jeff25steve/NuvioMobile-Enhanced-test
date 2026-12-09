package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MetaTrailerUrlsTest {
    @Test
    fun `accepts HTTP and HTTPS direct media URLs with a host`() {
        assertEquals("https://cdn.example/trailer.mp4", normalizeDirectTrailerUrl("  https://cdn.example/trailer.mp4  "))
        assertEquals("http://cdn.example/trailer.m3u8", normalizeDirectTrailerUrl("http://cdn.example/trailer.m3u8"))
        assertEquals("https://cdn.example:8443/trailer.mp4", normalizeDirectTrailerUrl("https://cdn.example:8443/trailer.mp4"))
        assertEquals("https://youtube.com.evil/trailer.mp4", normalizeDirectTrailerUrl("https://youtube.com.evil/trailer.mp4"))
    }

    @Test
    fun `rejects unsupported schemes malformed URLs and YouTube pages`() {
        listOf(
            "file:///data/local.mp4", "content://com.example.provider/trailer",
            "data:video/mp4;base64,AAAA", "javascript:alert(1)", "magnet:?xt=urn:btih:abc",
            "https://", "https:///trailer.mp4",
            "https://:80/trailer.mp4", "https://@/trailer.mp4",
            "https://user:pass@cdn.example/trailer.mp4",
            "https://cdn.example:abc/trailer.mp4", "https://cdn.example:99999/trailer.mp4",
            "https://www.youtube.com/watch?v=abc", "https://youtu.be/abc",
            "https://www.youtube.com./watch?v=abc", "https://m.youtube.com/watch?v=abc",
            "https://youtube-nocookie.com/embed/abc",
        ).forEach { url -> assertNull(normalizeDirectTrailerUrl(url), "Unexpectedly accepted $url") }
    }

    @Test
    fun `allows HTTPS image URLs for trailer thumbnails`() {
        assertEquals("https://img.youtube.com/vi/abc/hqdefault.jpg", normalizeHttpUrl("https://img.youtube.com/vi/abc/hqdefault.jpg"))
    }
}
