package com.nuvio.app.features.cloud

import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.Url
import io.ktor.http.hostWithPort
import io.ktor.http.parseUrl

internal data class WebDavEntry(
    val url: String,
    val name: String,
    val isCollection: Boolean,
    val sizeBytes: Long?,
    val contentType: String?,
)

internal class WebDavException(val status: Int, message: String) : Exception(message)

internal object WebDavClient {
    private const val MaxResponseBytes = 16 * 1024 * 1024
    private const val PropfindBody =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<d:propfind xmlns:d=\"DAV:\"><d:prop>" +
            "<d:resourcetype/><d:getcontentlength/><d:getcontenttype/><d:displayname/>" +
            "</d:prop></d:propfind>"

    private val responseRegex = Regex(
        "<(?:[A-Za-z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?response>",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val hrefRegex = Regex(
        "<(?:[A-Za-z0-9_-]+:)?href\\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?href>",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val collectionRegex = Regex("<(?:[A-Za-z0-9_-]+:)?collection\\b")
    private val lengthRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getcontentlength\\b[^>]*>\\s*(\\d+)\\s*<")
    private val typeRegex = Regex(
        "<(?:[A-Za-z0-9_-]+:)?getcontenttype\\b[^>]*>(.*?)<",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val displayNameRegex = Regex(
        "<(?:[A-Za-z0-9_-]+:)?displayname\\b[^>]*>(.*?)<",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val malformedEscapeRegex = Regex("%(?![0-9A-Fa-f]{2})")

    suspend fun list(connection: WebDavConnection, folderUrl: String): List<WebDavEntry> {
        val base = parseUrl(folderUrl)?.takeIf(::isSafeWebDavUrl)
            ?: throw WebDavException(0, "Invalid WebDAV folder URL")
        if (!webDavCredentialsAllowed(connection)) {
            throw WebDavException(0, "WebDAV credentials require an HTTPS connection")
        }
        val connectionUrl = parseUrl(connection.url)?.takeIf(::isSafeWebDavUrl)
            ?: throw WebDavException(0, "Invalid WebDAV connection URL")
        val collectionRoot = ensureTrailingSlashBeforeQuery(connection.url)
        val safeFolderUrl = resolveHref(collectionRoot, folderUrl)
        if (!sameOrigin(connectionUrl, base) || safeFolderUrl == null || safeFolderUrl != base.toString()) {
            throw WebDavException(0, "WebDAV folder URL is outside the configured collection")
        }

        val requestUrl = ensureTrailingSlashBeforeQuery(folderUrl)
        val response = httpRequestRaw(
            method = "PROPFIND",
            url = requestUrl,
            headers = connection.authorizationHeader + mapOf(
                "Depth" to "1",
                "Content-Type" to "application/xml; charset=utf-8",
            ),
            body = PropfindBody,
            followRedirects = false,
            maxResponseBodyBytes = MaxResponseBytes,
        )
        if (response.status !in 200..299) {
            throw WebDavException(response.status, "WebDAV ${response.status} ${response.statusText}".trim())
        }
        if ("\n...[truncated]" in response.body) {
            throw WebDavException(response.status, "WebDAV directory listing exceeded the response-size limit")
        }

        val selfPath = parseUrl(requestUrl)?.encodedPath?.trimEnd('/').orEmpty()
        return responseRegex.findAll(response.body).mapNotNull { match ->
            val block = match.groupValues[1]
            val href = hrefRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescapeXml)
                ?: return@mapNotNull null
            val url = resolveHref(requestUrl, href) ?: return@mapNotNull null
            if (parseUrl(url)?.encodedPath?.trimEnd('/') == selfPath) return@mapNotNull null
            val name = displayNameRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescapeXml)
                ?.takeIf { it.isNotBlank() }
                ?: percentDecode(parseUrl(url)?.encodedPath?.trimEnd('/')?.substringAfterLast('/').orEmpty())
            WebDavEntry(
                url = url,
                name = name,
                isCollection = collectionRegex.containsMatchIn(block),
                sizeBytes = lengthRegex.find(block)?.groupValues?.get(1)?.toLongOrNull(),
                contentType = typeRegex.find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() },
            )
        }.toList()
    }

    /**
     * RFC 4918 permits absolute URIs or absolute-path references for DAV href values.
     * Enforce the configured origin and collection path before returning any authenticated
     * request/playback URL. Relative, protocol-relative, user-info, traversal and fragments
     * are rejected rather than being resolved permissively.
     */
    internal fun resolveHref(baseUrl: String, href: String): String? {
        val base = parseUrl(baseUrl)?.takeIf(::isSafeWebDavUrl) ?: return null
        val reference = href.trim()
        if (
            reference.isBlank() ||
            reference.any(Char::isISOControl) ||
            reference.any { it == 92.toChar() } ||
            reference.startsWith("//") ||
            malformedEscapeRegex.containsMatchIn(reference.substringBefore('?').substringBefore('#')) ||
            hasUnsafePathSegment(reference.substringBefore('?').substringBefore('#'))
        ) return null

        val candidate = when {
            reference.startsWith("https://", ignoreCase = true) ||
                reference.startsWith("http://", ignoreCase = true) -> reference
            reference.startsWith("/") -> "${base.protocol.name}://${base.hostWithPort}$reference"
            else -> return null
        }
        val target = parseUrl(candidate)?.takeIf(::isSafeWebDavUrl) ?: return null
        if (!sameOrigin(base, target)) return null

        val basePath = base.encodedPath.trimEnd('/').ifEmpty { "/" }
        val targetPath = target.encodedPath.trimEnd('/').ifEmpty { "/" }
        val insideBasePath = basePath == "/" || targetPath == basePath || targetPath.startsWith("$basePath/")
        if (!insideBasePath || hasUnsafePathSegment(target.encodedPath)) return null

        return target.toString()
    }

    /**
     * Return only the validated encoded path for persistence. WebDAV href query parameters can
     * contain signed access tokens and must never be copied into the cloud-library cache.
     */
    internal fun filePathId(connection: WebDavConnection, href: String): String? {
        val safeUrl = resolveHref(connection.url, href) ?: return null
        return parseUrl(safeUrl)?.encodedPath?.takeIf { it.isNotBlank() }
    }

    private fun ensureTrailingSlashBeforeQuery(value: String): String {
        val queryIndex = value.indexOf('?')
        val path = if (queryIndex >= 0) value.substring(0, queryIndex) else value
        val query = if (queryIndex >= 0) value.substring(queryIndex) else ""
        return path.trimEnd('/') + "/" + query
    }

    private fun sameOrigin(first: Url, second: Url): Boolean =
        first.protocol.name.equals(second.protocol.name, ignoreCase = true) &&
            first.host.equals(second.host, ignoreCase = true) &&
            first.port == second.port

    private fun isSafeWebDavUrl(url: Url): Boolean =
        url.protocol.name.lowercase() in setOf("http", "https") &&
            url.host.isNotBlank() &&
            url.user == null &&
            url.password == null &&
            url.fragment.isEmpty() &&
            !malformedEscapeRegex.containsMatchIn(url.encodedPath) &&
            !hasUnsafePathSegment(url.encodedPath)

    private fun hasUnsafePathSegment(path: String): Boolean =
        path.split('/').any { segment ->
            if (segment.isEmpty()) return@any false
            var decoded = segment
            repeat(3) {
                decoded = percentDecode(decoded)
            }
            decoded == "." || decoded == ".." ||
                '/' in decoded || decoded.any { it == 92.toChar() } ||
                decoded.any(Char::isISOControl)
        }

    private fun unescapeXml(value: String): String =
        value.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")

    internal fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            c.toString().encodeToByteArray().forEach { byte -> bytes.add(byte) }
            i++
        }
        return bytes.toByteArray().decodeToString()
    }
}
