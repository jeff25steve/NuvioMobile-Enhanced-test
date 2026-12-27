package com.nuvio.app.features.cloud

import com.nuvio.app.core.concurrency.runCatchingUnlessCancelled
import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.servers.ServerStorage
import io.ktor.http.Url
import io.ktor.http.parseUrl
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.random.Random

internal expect object WebDavStorage {
    fun load(profileId: Int): String?
    fun save(payload: String, profileId: Int)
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

/** The commit itself must revalidate the captured operation after test suspension. */
internal suspend fun <T> testAndCommitOwnedConnection(
    canStart: () -> Boolean,
    test: suspend () -> T,
    commit: (T) -> Boolean,
): Boolean {
    if (!canStart()) return false
    val tested = test()
    currentCoroutineContext().ensureActive()
    return commit(tested)
}

object WebDavRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(WebDavConnection.serializer())
    private val _connections = MutableStateFlow<List<WebDavConnection>>(emptyList())
    val connections: StateFlow<List<WebDavConnection>> = _connections.asStateFlow()

    private fun readConnections(profileId: Int): List<WebDavConnection> =
        WebDavStorage.load(profileId)
            ?.let { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrNull() }
            .orEmpty()

    internal fun clearVisibleConnections() {
        _connections.value = emptyList()
    }

    fun reload(): List<WebDavConnection> =
        CloudLibraryRepository.captureOwnerOperation()?.let(::reload).orEmpty()

    internal fun reload(op: CloudOwnerOperation): List<WebDavConnection> =
        CloudLibraryRepository.withOwnerOperation(op) {
            readConnections(op.profileId).also { _connections.value = it }
        }.orEmpty()

    fun connection(providerId: String): WebDavConnection? =
        reload().firstOrNull { it.providerId.equals(providerId, ignoreCase = true) }

    internal fun connectionForCredential(fingerprint: String): WebDavConnection? =
        findConnectionForCredential(providerId = null, fingerprint = fingerprint)

    internal fun connectionForCredential(providerId: String, fingerprint: String): WebDavConnection? =
        findConnectionForCredential(providerId = providerId, fingerprint = fingerprint)

    /** Read the original owner's exact provider connection, never the active replacement's. */
    internal fun connectionForCredential(
        owner: CloudOwnerOperation,
        providerId: String,
        fingerprint: String,
    ): WebDavConnection? = CloudLibraryRepository.withProfileOwnerOperation(owner) {
        readConnections(owner.profileId).singleOrNull { connection ->
            connection.providerId.equals(providerId, ignoreCase = true) &&
                webDavCredentialFingerprint(connection) == fingerprint
        }
    }

    private fun findConnectionForCredential(providerId: String?, fingerprint: String): WebDavConnection? {
        val normalizedFingerprint = fingerprint.trim().takeIf { it.isNotBlank() } ?: return null
        return reload().firstOrNull { connection ->
            (providerId == null || connection.providerId.equals(providerId, ignoreCase = true)) &&
                webDavCredentialFingerprint(connection) == normalizedFingerprint
        }
    }

    internal fun provider(providerId: String): DebridProvider? =
        connection(providerId)?.let(::providerForConnection)

    internal fun credentials(op: CloudOwnerOperation): List<DebridServiceCredential> =
        reload(op).map { connection ->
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

    internal fun connectionForEdit(op: CloudOwnerOperation, expected: WebDavConnection): WebDavConnection? =
        CloudLibraryRepository.withOwnerOperation(op) {
            readConnections(op.profileId).singleOrNull { it.id == expected.id && it == expected }
        }

    private fun save(
        connection: WebDavConnection,
        op: CloudOwnerOperation,
        expectedExisting: WebDavConnection?,
    ): Boolean {
        val normalizedUrl = normalizeWebDavUrl(connection.url)
            ?: throw IllegalArgumentException("Invalid WebDAV URL")
        val normalized = connection.copy(url = normalizedUrl)
        require(webDavCredentialsAllowed(normalized)) {
            "WebDAV credentials require an HTTPS connection"
        }
        return mutateConnections(op) { current ->
            val sameId = current.filter { it.id == normalized.id }
            if (expectedExisting == null) {
                check(sameId.isEmpty()) { "Connection changed before saving" }
                current + normalized
            } else {
                check(sameId.singleOrNull() == expectedExisting) { "Connection changed before saving" }
                current.map { if (it.id == normalized.id) normalized else it }
            }
        }
    }

    internal fun remove(expected: WebDavConnection, op: CloudOwnerOperation): Boolean =
        mutateConnections(op) { current ->
            check(current.singleOrNull { it.id == expected.id } == expected) { "Connection changed before removing" }
            current.filterNot { it.id == expected.id }
        }

    private fun mutateConnections(
        op: CloudOwnerOperation,
        transform: (List<WebDavConnection>) -> List<WebDavConnection>,
    ): Boolean {
        val committed = CloudLibraryRepository.updateOwnedProviderConfiguration(op) {
            val current = readConnections(op.profileId)
            val updated = transform(current)
            val previous = current.associate { it.providerId to webDavCredentialFingerprint(it) }
            val next = updated.associate { it.providerId to webDavCredentialFingerprint(it) }
            val changed = (previous.keys + next.keys).filterTo(mutableSetOf()) { previous[it] != next[it] }
            changed to {
                WebDavStorage.save(json.encodeToString(serializer, updated), op.profileId)
                _connections.value = updated
                true
            }
        } == true
        if (committed) CloudLibraryRepository.refresh()
        return committed
    }

    internal suspend fun testAndSave(
        connection: WebDavConnection,
        op: CloudOwnerOperation,
        expectedExisting: WebDavConnection?,
    ): Boolean = testAndCommitOwnedConnection(
        canStart = {
            CloudLibraryRepository.withOwnerOperation(op) {
                val current = readConnections(op.profileId).filter { it.id == connection.id }
                if (expectedExisting == null) current.isEmpty() else current.singleOrNull() == expectedExisting
            } == true
        },
        test = { test(connection).getOrThrow() },
        commit = { save(connection, op, expectedExisting) },
    )

    suspend fun test(connection: WebDavConnection): Result<Int> =
        if (!webDavCredentialsAllowed(connection)) {
            Result.failure(IllegalArgumentException("WebDAV credentials require an HTTPS connection"))
        } else {
            runCatchingUnlessCancelled { WebDavClient.list(connection, connection.url).size }
        }
}
