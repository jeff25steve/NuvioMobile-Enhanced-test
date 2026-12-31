package com.nuvio.app.features.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.app.core.diagnostics.SentryNetworkBreadcrumbInterceptor
import com.nuvio.app.core.network.NetworkErrorInterceptor
import com.nuvio.app.core.network.IPv4FirstDns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

internal object PlayerPlaybackNetworking {
    internal const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val DEFAULT_STREAM_HEADERS = mapOf(
        "User-Agent" to DEFAULT_USER_AGENT,
    )

    internal const val FALLBACK_USER_AGENT = "NuvioPlayer/1.0"
    internal val UA_REJECTION_CODES = setOf(428, 403)
    private const val FALLBACK_UA_HOSTS_MAX = 64
    private val fallbackUaHosts: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    internal val userAgentFallbackInterceptor: Interceptor = UserAgentFallbackInterceptor()

    // Keep OkHttp's system-default certificate-chain and hostname verification.
    // Stream and subtitle URLs can originate from third-party add-ons.
    private val playbackHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(NetworkErrorInterceptor())
            .addInterceptor(userAgentFallbackInterceptor)
            .addInterceptor(SentryNetworkBreadcrumbInterceptor())
            .build()
    }

    private val loopbackPlaybackHttpClient: OkHttpClient by lazy {
        playbackHttpClient.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val requestChain = if (isLoopbackHost(request.url.host)) {
                    chain.withReadTimeout(65, TimeUnit.SECONDS)
                } else {
                    chain
                }
                requestChain.proceed(request)
            }
            .build()
    }

    /**
     * Independent subtitle transport: share connection resources and existing TLS/UA
     * behavior, never a playback source's default headers. On redirects, keep only
     * generated transport headers after the first origin change (even if it returns).
     */
    private class SubtitleRedirectScope(val origin: HttpUrl) {
        var crossedOrigin = false
    }

    private val subtitleRedirectTransportHeaders = setOf(
        "host", "connection", "accept-encoding", "range", "icy-metadata",
    )

    private val subtitleHttpClient by lazy {
        playbackHttpClient.newBuilder().apply {
            // Enter before the existing UA fallback interceptor. A fallback retry
            // of the same call must retain the origin-crossing latch.
            interceptors().add(0, Interceptor { chain ->
                val request = chain.request()
                val scoped = request.newBuilder()
                    .apply {
                        if (request.header("User-Agent") == null) header("User-Agent", DEFAULT_USER_AGENT)
                    }
                    .tag(SubtitleRedirectScope::class.java, SubtitleRedirectScope(request.url))
                    .build()
                chain.proceed(scoped)
            })
            addNetworkInterceptor { chain ->
                val request = chain.request()
                val scope = request.tag(SubtitleRedirectScope::class.java)
                    ?: throw IOException("Missing subtitle redirect scope")
                val origin = scope.origin
                val target = request.url
                if (origin.scheme != target.scheme || origin.host != target.host || origin.port != target.port) {
                    scope.crossedOrigin = true
                }
                // If-Range belongs to the exact prior response resource, not simply
                // its origin. Compare the actual wire path/query (fragments are not sent).
                if (request.header("If-Range") != null &&
                    (scope.crossedOrigin || origin.encodedPath != target.encodedPath ||
                        origin.encodedQuery != target.encodedQuery)
                ) {
                    throw IOException("Different-resource subtitle validator redirect refused")
                }
                if (!scope.crossedOrigin) {
                    chain.proceed(request)
                } else {
                    // A generated Range-only resume retains standard representation
                    // semantics. Strip explicit provider headers at the origin boundary.
                    val redirected = request.newBuilder()
                    request.headers.names().forEach { name ->
                        if (name.lowercase(Locale.ROOT) !in subtitleRedirectTransportHeaders) {
                            redirected.removeHeader(name)
                        }
                    }
                    // Do not carry a provider-supplied User-Agent across origins,
                    // but preserve the client's ordinary fallback behavior.
                    redirected.header("User-Agent",
                        if (request.header("User-Agent") == FALLBACK_USER_AGENT) FALLBACK_USER_AGENT else DEFAULT_USER_AGENT,
                    )
                    chain.proceed(redirected.build())
                }
            }
        }.build()
    }

    internal fun createSubtitleHttpDataSourceFactory(): DataSource.Factory =
        OkHttpDataSource.Factory(subtitleHttpClient)

    // Whole-body subtitle consumers historically allow up to 60s between reads.
    // Share the exact redirect/UA/TLS policy and connection resources, not media defaults.
    private val rawSubtitleHttpClient by lazy {
        subtitleHttpClient.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            // Network interceptors run on every actual exchange, including a
            // same-origin redirect or a UA retry after admission was revoked.
            // The raw reader supplies an opaque per-call source-owner fence.
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val admission = request.tag(RemoteSubtitleRequestAdmission::class.java)
                    ?: throw RemoteSubtitleReadException(RemoteSubtitleFailure.OWNER_CHANGED)
                admission.requireCurrent()
                chain.proceed(request)
            }
            .build()
    }

    internal fun createSubtitleHttpCall(request: Request): Call = rawSubtitleHttpClient.newCall(request)

    fun createHttpDataSourceFactory(
        defaultHeaders: Map<String, String> = emptyMap(),
        useLongReadTimeout: Boolean = false,
        callTimeoutMs: Long? = null,
    ): DataSource.Factory {
        val requestHeaders = sanitizeHeaders(defaultHeaders)
        val baseClient = if (useLongReadTimeout) loopbackPlaybackHttpClient else playbackHttpClient
        // Media3 applies explicit request properties to every independent DataSpec. Preserve
        // OkHttp's normal redirect credential boundary; never reinsert a stripped Authorization.
        // newBuilder() preserves the shared dispatcher, connection pool, DNS, TLS policy and
        // interceptors. Only the optional whole-call deadline differs for this inspection client.
        val client = callTimeoutMs?.let { timeoutMs ->
            require(timeoutMs > 0L) { "callTimeoutMs must be positive" }
            baseClient.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } ?: baseClient

        return OkHttpDataSource.Factory(client).apply {
            setDefaultRequestProperties(requestHeaders)
            if (requestHeaders.headerValue("User-Agent") == null) {
                setUserAgent(DEFAULT_USER_AGENT)
            }
        }
    }

    fun createDataSourceFactory(
        context: Context,
        defaultHeaders: Map<String, String> = emptyMap(),
        useLongReadTimeout: Boolean = false,
    ): DataSource.Factory {
        return DefaultDataSource.Factory(
            context,
            createHttpDataSourceFactory(defaultHeaders, useLongReadTimeout),
        )
    }

    fun openConnection(
        url: String,
        headers: Map<String, String>,
        method: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        range: String? = null,
    ): HttpURLConnection {
        val mergedHeaders = withDefaultUserAgent(headers)
        val initialHost = hostForUrl(url)
        val startedFromCache = initialHost != null &&
            initialHost in fallbackUaHosts &&
            isBrowserUserAgent(mergedHeaders.headerValue("User-Agent"))
        val firstHeaders = if (startedFromCache) withFallbackUserAgent(mergedHeaders) else mergedHeaders
        val connection = newConnection(url, firstHeaders, method, connectTimeoutMs, readTimeoutMs, range)
        val responseCode = runCatching { connection.responseCode }.getOrNull()

        if (startedFromCache) {
            if (responseCode == null || responseCode !in UA_REJECTION_CODES) return connection
            fallbackUaHosts.remove(initialHost)
            connection.disconnect()
            return newConnection(url, mergedHeaders, method, connectTimeoutMs, readTimeoutMs, range)
        }

        val rejected = responseCode != null && responseCode in UA_REJECTION_CODES &&
            isBrowserUserAgent(mergedHeaders.headerValue("User-Agent"))
        if (!rejected) return connection

        val rejectedHost = runCatching { connection.url?.host?.lowercase(Locale.ROOT) }.getOrNull() ?: initialHost
        connection.disconnect()
        val retryConnection = newConnection(
            url,
            withFallbackUserAgent(mergedHeaders),
            method,
            connectTimeoutMs,
            readTimeoutMs,
            range,
        )
        val retryCode = runCatching { retryConnection.responseCode }.getOrNull()
        if (retryCode != null && retryCode in 200..299 && rejectedHost != null) {
            rememberFallbackUserAgentHostName(rejectedHost)
        }
        return retryConnection
    }

    private fun newConnection(
        url: String,
        headers: Map<String, String>,
        method: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        range: String?,
    ): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        // Keep the platform's normal TLS certificate-chain and hostname verification.
        instanceFollowRedirects = true
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        requestMethod = method
        setRequestProperty("User-Agent", headers.headerValue("User-Agent") ?: DEFAULT_USER_AGENT)
        headers.forEach { (key, value) ->
            if (key.equals("Range", ignoreCase = true)) return@forEach
            if (key.equals("User-Agent", ignoreCase = true)) return@forEach
            setRequestProperty(key, value)
        }
        range?.let { setRequestProperty("Range", it) }
    }

    private fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapNotNull { (rawKey, rawValue) ->
            val key = rawKey.trim()
            val value = rawValue.trim()
            if (key.isBlank() || value.isBlank() || key.equals("Range", ignoreCase = true)) {
                null
            } else {
                key to value
            }
        }.toMap()

    private fun isLoopbackHost(host: String): Boolean = when (host.lowercase(Locale.ROOT)) {
        "127.0.0.1", "localhost", "::1", "[::1]" -> true
        else -> false
    }

    private fun hostForUrl(url: String): String? =
        runCatching { URL(url).host.lowercase(Locale.ROOT) }.getOrNull()

    internal fun isBrowserUserAgent(userAgent: String?): Boolean =
        userAgent?.trim()?.startsWith("Mozilla/", ignoreCase = true) == true

    internal fun effectiveUserAgent(headers: Map<String, String>): String =
        headers.headerValue("User-Agent")?.trim()?.takeIf(String::isNotEmpty) ?: DEFAULT_USER_AGENT

    internal fun withFallbackUserAgent(headers: Map<String, String>): Map<String, String> {
        val updated = LinkedHashMap<String, String>(headers.size + 1)
        headers.forEach { (key, value) ->
            if (!key.equals("User-Agent", ignoreCase = true)) updated[key] = value
        }
        updated["User-Agent"] = FALLBACK_USER_AGENT
        return updated
    }

    internal fun shouldRetryWithFallbackUserAgent(
        httpStatus: Int?,
        headers: Map<String, String>,
        alreadyRetried: Boolean,
    ): Boolean = !alreadyRetried &&
        httpStatus != null &&
        httpStatus in UA_REJECTION_CODES &&
        isBrowserUserAgent(effectiveUserAgent(headers))

    internal data class MpvUserAgentRetryDecision(
        val headers: Map<String, String>,
        val forgetCachedHost: Boolean,
    )

    internal fun mpvRetryDecision(
        httpStatus: Int?,
        sourceUrl: String,
        originalHeaders: Map<String, String>,
        currentHeaders: Map<String, String>,
        startedWithCachedFallbackUa: Boolean,
        alreadyRetried: Boolean,
    ): MpvUserAgentRetryDecision? {
        if (startedWithCachedFallbackUa && httpStatus != null && httpStatus in UA_REJECTION_CODES) {
            return MpvUserAgentRetryDecision(
                headers = originalHeaders,
                forgetCachedHost = true,
            )
        }
        if (!shouldRetryWithFallbackUserAgent(httpStatus, currentHeaders, alreadyRetried)) {
            return null
        }
        return MpvUserAgentRetryDecision(
            headers = withFallbackUserAgent(currentHeaders),
            forgetCachedHost = false,
        )
    }

    internal fun resolvePlaybackHeadersForUrl(
        url: String,
        headers: Map<String, String>,
    ): Map<String, String> {
        val host = hostForUrl(url) ?: return headers
        if (host !in fallbackUaHosts || !isBrowserUserAgent(effectiveUserAgent(headers))) return headers
        return withFallbackUserAgent(headers)
    }

    internal fun isFallbackUserAgentHost(url: String): Boolean =
        hostForUrl(url)?.let { it in fallbackUaHosts } == true

    internal fun rememberFallbackUserAgentHost(url: String) {
        hostForUrl(url)?.let(::rememberFallbackUserAgentHostName)
    }

    internal fun forgetFallbackUserAgentHost(url: String) {
        hostForUrl(url)?.let(fallbackUaHosts::remove)
    }

    private fun rememberFallbackUserAgentHostName(host: String) {
        if (isLoopbackHost(host)) return
        if (fallbackUaHosts.size >= FALLBACK_UA_HOSTS_MAX) fallbackUaHosts.clear()
        fallbackUaHosts.add(host)
    }

    internal fun clearFallbackUserAgentHostsForTest() {
        fallbackUaHosts.clear()
    }

    internal fun extractMpvUserAgentAndHeaders(headers: Map<String, String>): Pair<String, Map<String, String>> {
        val sanitized = sanitizeHeaders(headers)
        val userAgent = sanitized.headerValue("User-Agent")?.trim()?.takeIf(String::isNotEmpty)
            ?: DEFAULT_USER_AGENT
        val otherHeaders = sanitized.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        return userAgent to otherHeaders
    }

    internal class UserAgentFallbackInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val initialUa = request.header("User-Agent")
            val initialHost = request.url.host.lowercase(Locale.ROOT)

            if (isBrowserUserAgent(initialUa) && initialHost in fallbackUaHosts) {
                val cachedResponse = chain.proceed(withFallbackUserAgent(request))
                if (cachedResponse.code !in UA_REJECTION_CODES) return cachedResponse
                fallbackUaHosts.remove(initialHost)
                cachedResponse.close()
                return chain.proceed(request)
            }

            val response = chain.proceed(request)
            val sentUa = initialUa ?: response.networkResponse?.request?.header("User-Agent")
            if (response.code !in UA_REJECTION_CODES || !isBrowserUserAgent(sentUa)) return response

            val rejectedHost = response.request.url.host.lowercase(Locale.ROOT)
            response.close()
            val retry = chain.proceed(withFallbackUserAgent(request))
            if (retry.isSuccessful) rememberFallbackUserAgentHostName(rejectedHost)
            return retry
        }
    }

    private fun withFallbackUserAgent(request: Request): Request =
        request.newBuilder().header("User-Agent", FALLBACK_USER_AGENT).build()

    private fun withDefaultUserAgent(headers: Map<String, String>): Map<String, String> {
        val sanitized = sanitizeHeaders(headers)
        if (sanitized.headerValue("User-Agent") != null) return sanitized
        return DEFAULT_STREAM_HEADERS + sanitized
    }

    private fun Map<String, String>.headerValue(name: String): String? =
        entries.firstOrNull { (key, _) -> key.equals(name, ignoreCase = true) }?.value
}
