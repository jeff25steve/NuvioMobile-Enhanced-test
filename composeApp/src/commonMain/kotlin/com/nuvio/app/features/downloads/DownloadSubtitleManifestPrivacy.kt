package com.nuvio.app.features.downloads

import io.ktor.util.sha256
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val SUBTITLE_SOURCE_IDENTITY_DOMAIN = "nuvio-download-subtitle-url-v1\u0000"

/** Exact URL identity for local duplicate detection, never a reusable source URL. */
internal fun downloadSubtitleSourceIdentity(url: String): String =
    sha256((SUBTITLE_SOURCE_IDENTITY_DOMAIN + url).encodeToByteArray()).toHexString()

private fun String.isSubtitleSourceIdentity(): Boolean =
    length == 64 && all { it in '0'..'9' || it in 'a'..'f' }

/**
 * Remove legacy raw source URLs before decoding the local manifest. Preserve
 * every other field and return the original bytes for already-clean records,
 * so a valid legacy record is rewritten at most once after successful storage.
 */
internal class DownloadSubtitleManifestAdmission(
    val root: JsonElement,
    val rewritten: String?,
)

internal fun admitDownloadSubtitleManifest(raw: String): DownloadSubtitleManifestAdmission {
    val parsed = Json.parseToJsonElement(raw)
    val root = parsed as? JsonObject ?: return DownloadSubtitleManifestAdmission(parsed, null)
    val tracks = root["tracks"] as? JsonArray ?: return DownloadSubtitleManifestAdmission(root, null)
    var changed = false
    val sanitized = tracks.map { element ->
        val row = element as? JsonObject ?: return@map element
        val legacy = row["sourceUrl"]
        val existing = row["sourceIdentity"]
        val existingIdentity = (existing as? JsonPrimitive)?.takeIf { it.isString }
            ?.content?.takeIf { it.isSubtitleSourceIdentity() }
        val legacyUrl = (legacy as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (legacy == null && (existing == null || existingIdentity != null)) return@map row
        val identity = legacyUrl?.let(::downloadSubtitleSourceIdentity) ?: existingIdentity
        changed = true
        JsonObject(row.toMutableMap().apply {
            remove("sourceUrl")
            remove("sourceIdentity")
            if (identity != null) put("sourceIdentity", JsonPrimitive(identity))
        })
    }
    if (!changed) return DownloadSubtitleManifestAdmission(root, null)
    val clean = JsonObject(root.toMutableMap().apply { put("tracks", JsonArray(sanitized)) })
    return DownloadSubtitleManifestAdmission(clean, Json.encodeToString(JsonObject.serializer(), clean))
}

/**
 * All local manifest IO goes through this short gate. Parsing, hashing,
 * encoding and network requests stay outside it. A migration based on a
 * stale read cannot overwrite a manifest advanced by the download worker.
 */
internal object DownloadSubtitleManifestIo {
    // Fixed stripes avoid an unbounded per-download lock registry and keep
    // unrelated downloads independent during existing directory operations.
    private val locks = Array(32) { SynchronizedObject() }

    private fun index(directory: String): Int = (directory.hashCode() and Int.MAX_VALUE) % locks.size

    fun <T> withDirectory(directory: String, action: () -> T): T =
        synchronized(locks[index(directory)]) { action() }

    fun <T> withDirectories(first: String, second: String, action: () -> T): T {
        val a = index(first)
        val b = index(second)
        return synchronized(locks[minOf(a, b)]) {
            if (a == b) action() else synchronized(locks[maxOf(a, b)]) { action() }
        }
    }

    fun rewriteIfCurrent(
        directory: String,
        expected: String,
        replacement: String,
        read: () -> String?,
        write: (String) -> Unit,
    ): Boolean = withDirectory(directory) {
        if (read() != expected) false
        else {
            write(replacement)
            true
        }
    }
}
