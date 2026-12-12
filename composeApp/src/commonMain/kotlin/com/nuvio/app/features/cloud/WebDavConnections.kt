package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.servers.ServerStorage
import io.ktor.http.Url
import io.ktor.http.parseUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.random.Random

internal expect object WebDavStorage {
    fun load(): String?
    fun save(payload: String)
}

@Serializable
data class WebDavConnection(
    val id: String,
    val name: String,
    val url: String,
    val username: String = "",
    val password: String = "",
) {
    val providerId: String
        get() = "$WebDavProviderPrefix$id"

    val authorizationHeader: Map<String, String>
        get() = if (
            (username.isBlank() && password.isBlank()) ||
            parseWebDavUrl(url)?.protocol?.name != "https"
        ) {
            emptyMap()
        } else {
            mapOf("Authorization" to "Basic ${Base64.encode("$username:$password".encodeToByteArray())}")
        }

    override fun toString(): String =
        "WebDavConnection(id=$id, name=$name, hasUrl=${url.isNotBlank()}, " +
            "hasUsername=${username.isNotBlank()}, hasPassword=${password.isNotBlank()})"
}


internal fun webDavCredentialFingerprint(connection: WebDavConnection): String =
    ProfilePinCrypto.sha256Hex(
        buildString {
            fun appendField(value: String) {
                append(value.length).append(':').append(value).append(';')
            }
            appendField(connection.url.trimEnd('/'))
            appendField(connection.username)
            appendField(connection.password)
        },
    )

internal const val WebDavProviderPrefix = "webdav-"

internal fun isWebDavProviderId(providerId: String?): Boolean =
    providerId?.startsWith(WebDavProviderPrefix, ignoreCase = true) == true

internal fun parseWebDavUrl(raw: String): Url? {
    val trimmed = raw.trim()
    if (trimmed.isBlank() || trimmed.any(Char::isISOControl) || trimmed.any { it == 92.toChar() }) {
        return null
    }
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val parsed = parseUrl(withScheme) ?: return null
    if (
        parsed.protocol.name !in setOf("http", "https") ||
        parsed.host.isBlank() ||
        parsed.user != null ||
        parsed.password != null ||
        parsed.fragment.isNotEmpty() ||
        hasUnsafeWebDavPath(parsed.encodedPath)
    ) return null
    return parsed
}

internal fun normalizeWebDavUrl(raw: String): String? =
    parseWebDavUrl(raw)?.toString()?.trimEnd('/')

internal fun webDavCredentialsAllowed(connection: WebDavConnection): Boolean {
    val parsed = parseWebDavUrl(connection.url) ?: return false
    return (connection.username.isBlank() && connection.password.isBlank()) ||
        parsed.protocol.name == "https"
}

private fun hasUnsafeWebDavPath(path: String): Boolean =
    path.split('/').any { segment ->
        if (segment.isEmpty()) return@any false
        val decoded = WebDavClient.percentDecode(segment)
        decoded == "." || decoded == ".." ||
            '/' in decoded || decoded.any { it == 92.toChar() } ||
            decoded.any(Char::isISOControl)
    }

object WebDavRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(WebDavConnection.serializer())
    private val _connections = MutableStateFlow<List<WebDavConnection>>(emptyList())
    val connections: StateFlow<List<WebDavConnection>> = _connections.asStateFlow()

    fun reload(): List<WebDavConnection> {
        val loaded = WebDavStorage.load()
            ?.let { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrNull() }
            .orEmpty()
        _connections.value = loaded
        return loaded
    }

    fun connection(providerId: String): WebDavConnection? =
        reload().firstOrNull { it.providerId.equals(providerId, ignoreCase = true) }

    internal fun connectionForCredential(fingerprint: String): WebDavConnection? =
        findConnectionForCredential(providerId = null, fingerprint = fingerprint)

    internal fun connectionForCredential(providerId: String, fingerprint: String): WebDavConnection? =
        findConnectionForCredential(providerId = providerId, fingerprint = fingerprint)

    private fun findConnectionForCredential(providerId: String?, fingerprint: String): WebDavConnection? {
        val normalizedFingerprint = fingerprint.trim().takeIf { it.isNotBlank() } ?: return null
        return reload().firstOrNull { connection ->
            (providerId == null || connection.providerId.equals(providerId, ignoreCase = true)) &&
                webDavCredentialFingerprint(connection) == normalizedFingerprint
        }
    }

    internal fun provider(providerId: String): DebridProvider? =
        connection(providerId)?.let(::providerForConnection)

    internal fun credentials(): List<DebridServiceCredential> =
        reload().map { connection ->
            DebridServiceCredential(
                provider = providerForConnection(connection),
                apiKey = webDavCredentialFingerprint(connection),
            )
        }

    private fun providerForConnection(connection: WebDavConnection): DebridProvider =
        DebridProvider(
            id = connection.providerId,
            displayName = connection.name,
            shortName = connection.name,
            visibleInUi = false,
            capabilities = setOf(DebridProviderCapability.CloudLibrary),
        )

    fun newId(): String = Random.nextLong().toULong().toString(36)

    fun save(connection: WebDavConnection) {
        val normalizedUrl = normalizeWebDavUrl(connection.url)
            ?: throw IllegalArgumentException("Invalid WebDAV URL")
        val normalized = connection.copy(url = normalizedUrl)
        require(webDavCredentialsAllowed(normalized)) {
            "WebDAV credentials require an HTTPS connection"
        }
        val current = reload()
        val updated = if (current.any { it.id == normalized.id }) {
            current.map { if (it.id == normalized.id) normalized else it }
        } else {
            current + normalized
        }
        persist(updated)
    }

    fun remove(id: String) {
        persist(reload().filterNot { it.id == id })
    }

    private fun persist(connections: List<WebDavConnection>) {
        WebDavStorage.save(json.encodeToString(serializer, connections))
        _connections.value = connections
        CloudLibraryRepository.refresh()
    }

    suspend fun test(connection: WebDavConnection): Result<Int> =
        if (!webDavCredentialsAllowed(connection)) {
            Result.failure(IllegalArgumentException("WebDAV credentials require an HTTPS connection"))
        } else {
            runCatching { WebDavClient.list(connection, connection.url).size }
        }
}
