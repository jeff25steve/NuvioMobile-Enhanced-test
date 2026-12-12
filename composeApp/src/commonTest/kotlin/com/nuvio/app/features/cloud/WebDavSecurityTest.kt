package com.nuvio.app.features.cloud

import com.nuvio.app.features.addons.addonRequestMethodAllowsBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebDavSecurityTest {
    @Test
    fun `href cannot change origin or escape the requested collection`() {
        val base = "https://dav.example.test/library/films/"
        assertEquals(
            "https://dav.example.test/library/films/movie.mkv",
            WebDavClient.resolveHref(base, "/library/films/movie.mkv"),
        )
        assertNull(WebDavClient.resolveHref(base, "https://attacker.example.test/steal"))
        assertNull(WebDavClient.resolveHref(base, "http://dav.example.test/library/films/movie.mkv"))
        assertNull(WebDavClient.resolveHref(base, "https://dav.example.test:8443/library/films/movie.mkv"))
        assertNull(WebDavClient.resolveHref(base, "/library/private/movie.mkv"))
        assertNull(WebDavClient.resolveHref(base, "/library/films/%2e%2e/private.mkv"))
        assertNull(WebDavClient.resolveHref(base, "//attacker.example.test/steal"))
        assertNull(WebDavClient.resolveHref(base, "relative/movie.mkv"))
        assertNull(WebDavClient.resolveHref(base, "https://user:pass@dav.example.test/library/films/file.mkv"))
    }

    @Test
    fun `credentials require tls and safe normalized urls reject userinfo and traversal`() {
        val authenticatedHttp = WebDavConnection(
            id = "1",
            name = "NAS",
            url = "http://nas.example.test/dav",
            username = "alice",
            password = "secret",
        )
        val authenticatedHttps = authenticatedHttp.copy(url = "https://nas.example.test/dav")
        val anonymousHttp = authenticatedHttp.copy(username = "", password = "")

        assertFalse(webDavCredentialsAllowed(authenticatedHttp))
        assertTrue(authenticatedHttp.authorizationHeader.isEmpty())
        assertTrue(webDavCredentialsAllowed(authenticatedHttps))
        assertTrue(authenticatedHttps.authorizationHeader.containsKey("Authorization"))
        assertTrue(webDavCredentialsAllowed(anonymousHttp))
        assertNull(normalizeWebDavUrl("https://alice:secret@nas.example.test/dav"))
        assertNull(normalizeWebDavUrl("https://nas.example.test/dav/../private"))
        assertNull(normalizeWebDavUrl("file:///private"))
        assertEquals("https://nas.example.test/dav", normalizeWebDavUrl("nas.example.test/dav"))
    }

    @Test
    fun `WebDAV PROPFIND sends its XML request body`() {
        assertTrue(addonRequestMethodAllowsBody("PROPFIND"))
        assertTrue(addonRequestMethodAllowsBody("propfind"))
        assertFalse(addonRequestMethodAllowsBody("GET"))
    }
}
