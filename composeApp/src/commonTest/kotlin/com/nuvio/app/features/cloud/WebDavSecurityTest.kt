package com.nuvio.app.features.cloud

import com.nuvio.app.features.addons.addonRequestMethodAllowsBody
import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class WebDavSecurityTest {

    @Test
    fun credentialFingerprintsAndDebugStringsDoNotExposeWebDavSecrets() {
        val connection = WebDavConnection(
            id = "safe-id",
            name = "NAS",
            url = "https://dav.example.test/library?token=signed-url-token",
            username = "private-user",
            password = "private-password",
        )
        val fingerprint = webDavCredentialFingerprint(connection)
        assertEquals(fingerprint, webDavCredentialFingerprint(connection.copy()))
        assertNotEquals(fingerprint, webDavCredentialFingerprint(connection.copy(password = "another-password")))
        assertFalse(fingerprint.contains("dav.example.test"))
        assertFalse(fingerprint.contains("private-user"))
        assertFalse(fingerprint.contains("private-password"))

        val connectionDebug = connection.toString()
        assertFalse(connectionDebug.contains("signed-url-token"))
        assertFalse(connectionDebug.contains("private-user"))
        assertFalse(connectionDebug.contains("private-password"))
        assertTrue(connectionDebug.contains("hasPassword=true"))

        val credential = DebridServiceCredential(
            provider = DebridProvider(id = "example", displayName = "Example", shortName = "Example"),
            apiKey = "provider-api-secret",
        )
        assertFalse(credential.toString().contains("provider-api-secret"))
        assertTrue(credential.toString().contains("hasApiKey=true"))
    }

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
    fun `persisted file identity drops signed query parameters and keeps collection boundaries`() {
        val connection = WebDavConnection(
            id = "signed",
            name = "Signed NAS",
            url = "https://dav.example.test/library",
        )

        assertEquals(
            "/library/movie.mkv",
            WebDavClient.filePathId(
                connection,
                "https://dav.example.test/library/movie.mkv?token=private-signed-token",
            ),
        )
        assertNull(
            WebDavClient.filePathId(
                connection,
                "https://attacker.example.test/library/movie.mkv?token=private-signed-token",
            ),
        )
        assertNull(
            WebDavClient.filePathId(
                connection,
                "https://dav.example.test/private/movie.mkv?token=private-signed-token",
            ),
        )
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
