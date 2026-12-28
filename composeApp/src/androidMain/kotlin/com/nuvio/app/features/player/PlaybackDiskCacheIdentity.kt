package com.nuvio.app.features.player

import java.security.MessageDigest
import java.util.UUID
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

private const val PLAYBACK_CACHE_KEY_VERSION = "nuvio-vod-v2"
private val playbackCacheProcessId = UUID.randomUUID().toString()

/** Blank legacy/anonymous profile records can reuse within an exact selection, never a later owner. */
internal fun playbackCacheProfileComponent(
    recordId: String,
    selectionRevision: Long,
    processId: String = playbackCacheProcessId,
): List<String> = if (recordId.isNotBlank()) {
    listOf("record", recordId)
} else {
    listOf("selection", processId, selectionRevision.toString())
}

internal fun playbackCacheNamespacePrefix(namespace: String): String =
    "$PLAYBACK_CACHE_KEY_VERSION/$namespace/"

internal fun isOwnedPlaybackCacheKey(key: String): Boolean {
    val parts = key.split('/', limit = 3)
    if (parts.size != 3 || parts[0] != PLAYBACK_CACHE_KEY_VERSION) return false
    val namespace = parts[1]
    if (runCatching { UUID.fromString(namespace).toString() == namespace }.getOrDefault(false).not()) return false
    val digest = parts[2]
    return digest.length == 64 && digest.all { it in '0'..'9' || it in 'a'..'f' }
}

/** The persisted key contains only an opaque digest, not URL, account or header values. */
internal fun playbackCacheResourceKey(
    namespace: String,
    ownerComponents: List<String>,
    url: String,
    explicitKey: String?,
    httpMethod: Int,
    httpBody: ByteArray?,
    sourceRequestHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    dataSpecHeaders: Map<String, String>,
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun size(value: Int) {
        digest.update((value ushr 24).toByte())
        digest.update((value ushr 16).toByte())
        digest.update((value ushr 8).toByte())
        digest.update(value.toByte())
    }
    fun bytes(value: ByteArray?) {
        size(value?.size ?: -1)
        if (value != null) digest.update(value)
    }
    fun field(value: String?) = bytes(value?.toByteArray(Charsets.UTF_8))
    fun headers(values: Map<String, String>) {
        size(values.size)
        values.entries.sortedBy { it.key }.forEach { (name, value) ->
            field(name)
            field(value)
        }
    }

    size(ownerComponents.size)
    ownerComponents.forEach(::field)
    field(url)
    field(explicitKey)
    size(httpMethod)
    bytes(httpBody)
    headers(sourceRequestHeaders)
    headers(sourceResponseHeaders)
    headers(dataSpecHeaders)
    val alphabet = "0123456789abcdef"
    val hash = digest.digest()
    val hex = CharArray(hash.size * 2)
    for (index in hash.indices) {
        val value = hash[index].toInt() and 0xff
        hex[index * 2] = alphabet[value ushr 4]
        hex[index * 2 + 1] = alphabet[value and 0x0f]
    }
    return playbackCacheNamespacePrefix(namespace) + hex.concatToString()
}

private val persistentCacheCredentialHeaders = setOf(
    "authorization", "proxy-authorization", "cookie", "cookie2", "set-cookie",
    "api-key", "x-api-key", "x-auth-token", "x-access-token", "x-addon-token",
    "x-emby-token", "x-mediabrowser-token", "x-plex-token", "x-jellyfin-token",
    "x-session-token", "x-forwarded-authorization",
)
private val persistentCacheCredentialQueryKeys = setOf(
    "token", "access_token", "access-token", "accesstoken", "auth", "authorization",
    "auth_token", "authtoken", "accesskey", "access_key", "authkey", "auth_key",
    "authsig", "authsignature", "accesssignature", "accesssig", "hmac", "jwt", "session_token", "sessiontoken",
    "api_key", "api-key", "apikey", "sig", "signature",
    "x-amz-signature", "x-amz-credential", "x-amz-security-token",
    "x-goog-signature", "x-goog-credential", "key-pair-id", "x-plex-token", "x-emby-token",
)

/**
 * Persistent media caching remains opt-in but doesn't outlive recognizable request grants.
 * Exact names only: benign quality/format/query text is not guessed to be a credential.
 */
internal fun canPersistPlaybackDiskRequest(
    url: String,
    sourceHeaders: Map<String, String>,
    responseHeaders: Map<String, String>,
    requestHeaders: Map<String, String>,
): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    val host = uri.host?.lowercase(Locale.ROOT)
    if ((scheme != "http" && scheme != "https") || host.isNullOrBlank() ||
        host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]" ||
        uri.rawUserInfo != null
    ) return false
    fun hasCredentialHeader(headers: Map<String, String>): Boolean =
        headers.keys.any { it.trim().lowercase(Locale.ROOT) in persistentCacheCredentialHeaders }
    if (hasCredentialHeader(sourceHeaders) || hasCredentialHeader(requestHeaders) ||
        hasCredentialHeader(responseHeaders)
    ) return false
    val query = uri.rawQuery ?: return true
    for (parameter in query.split('&', ';')) {
        val rawName = parameter.substringBefore('=')
        val name = runCatching { URLDecoder.decode(rawName, Charsets.UTF_8.name()) }.getOrNull()
            ?: return false
        if (name.lowercase(Locale.ROOT) in persistentCacheCredentialQueryKeys) return false
    }
    return true
}

/**
 * Local disk I/O may proceed concurrently; account wipe exclusively revokes the generation.
 * No upstream read, network request or auth/profile lock runs inside this fence.
 */
internal class PlaybackCacheWriteFence(initialNamespace: String) {
    private val lock = ReentrantReadWriteLock(true)
    private var currentNamespace = initialNamespace
    private val pendingFiles = ConcurrentHashMap.newKeySet<File>()

    fun <T> runIfCurrent(namespace: String, action: () -> T): T? = lock.read {
        if (namespace == currentNamespace) action() else null
    }

    /** Old sinks must still close their local file descriptors after a wipe. */
    fun <T> runForCleanup(action: () -> T): T = lock.read(action)

    fun trackPending(file: File) { pendingFiles.add(file) }
    fun forgetPending(file: File) { pendingFiles.remove(file) }

    fun rotate(namespace: String, clearOldData: () -> Unit) = lock.write {
        currentNamespace = namespace
        var failure: Exception? = null
        try {
            clearOldData()
        } catch (error: Exception) {
            failure = error
        }
        // CacheDataSink open/write holds the read side until its pending path is physically
        // opened. Once exclusive, no old sink can create another visible file.
        var pendingFailed = false
        for (file in pendingFiles.toList()) {
            if (!file.exists() || file.delete()) pendingFiles.remove(file)
            else pendingFailed = true
        }
        if (pendingFailed) {
            val error = IllegalStateException("Playback disk cache pending files could not be cleared")
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        failure?.let { throw it }
    }
}
