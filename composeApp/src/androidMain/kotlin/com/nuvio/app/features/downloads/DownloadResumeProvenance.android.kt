package com.nuvio.app.features.downloads

import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl
import okhttp3.Request

/**
 * Per-transfer HMAC key. Its serialization is only for the existing encrypted
 * download source sidecar; no raw credential fingerprint/verifier is persisted.
 */
internal class DownloadResumeKey private constructor(private val key: ByteArray) {
    internal fun encodeForEncryptedStorage(): String = key.lowerHex()

    internal fun fingerprint(request: Request): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        // Length framing distinguishes null, empty, delimiter-containing values
        // and all header orders/values without retaining any raw representation.
        mac.addPart("nuvio-download-wire-representation-v1")
        val url = request.url
        mac.addPart(url.scheme)
        mac.addPart(url.host)
        mac.addPart(url.port.toString())
        mac.addPart(url.encodedPath)
        mac.addPart(url.encodedQuery)
        val names = request.headers.names().map { it.lowercase(Locale.ROOT) }
            .filter { it !in REPRESENTATION_EXCLUDED_HEADERS }.distinct().sorted()
        mac.addPart(names.size.toString())
        for (name in names) {
            mac.addPart(name)
            val values = request.headers.values(name)
            mac.addPart(values.size.toString())
            values.forEach { mac.addPart(it) }
        }
        return mac.doFinal().lowerHex()
    }

    override fun toString(): String = "DownloadResumeKey(redacted)"

    companion object {
        private val random = SecureRandom()

        fun generate(): DownloadResumeKey =
            DownloadResumeKey(ByteArray(32).also(random::nextBytes))

        fun fromEncryptedStorage(value: String?): DownloadResumeKey? {
            if (!isDownloadRepresentationFingerprint(value)) return null
            val hex = requireNotNull(value)
            return DownloadResumeKey(ByteArray(32) { index ->
                ((hex[index * 2].digitToInt(16) shl 4) or hex[index * 2 + 1].digitToInt(16)).toByte()
            })
        }
    }
}

internal fun isDownloadRepresentationFingerprint(value: String?): Boolean =
    value != null && value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

private val REPRESENTATION_EXCLUDED_HEADERS = setOf("range", "if-range")

private fun Mac.addPart(value: String?) {
    val bytes = value?.toByteArray(Charsets.UTF_8)
    val size = bytes?.size ?: -1
    update(byteArrayOf(
        (size ushr 24).toByte(), (size ushr 16).toByte(),
        (size ushr 8).toByte(), size.toByte(),
    ))
    if (bytes != null) update(bytes)
}

private fun ByteArray.lowerHex(): String = buildString(size * 2) {
    val digits = "0123456789abcdef"
    for (byte in this@lowerHex) {
        val value = byte.toInt() and 0xff
        append(digits[value ushr 4])
        append(digits[value and 0xf])
    }
}

/**
 * One actual transfer call's exchange proof. OkHttp follows redirects in a
 * single call; every network exchange is independently checked after origin
 * header isolation, before adding generated conditional headers.
 */
internal class DownloadRepresentationExchange(
    private val key: DownloadResumeKey,
    private val offset: Long,
    private val validator: String?,
    private val expectedFingerprint: String?,
) {
    private var lastTarget: HttpUrl? = null
    private var lastFingerprint: String? = null
    private var sentRange = false

    fun prepare(request: Request): Request {
        val fingerprint = key.fingerprint(request)
        lastTarget = request.url
        lastFingerprint = fingerprint
        val admitted = offset > 0L && validator != null &&
            isDownloadRepresentationFingerprint(expectedFingerprint) &&
            fingerprint == expectedFingerprint
        val builder = request.newBuilder().removeHeader("Range").removeHeader("If-Range")
        if (admitted) {
            builder.header("Range", "bytes=$offset-")
            builder.header("If-Range", requireNotNull(validator))
        }
        sentRange = admitted
        return builder.build()
    }

    fun fingerprintFor(url: HttpUrl): String? =
        lastFingerprint.takeIf { sameWireTarget(lastTarget, url) }

    fun sentRangeFor(url: HttpUrl): Boolean =
        sentRange && sameWireTarget(lastTarget, url)

    override fun toString(): String = "DownloadRepresentationExchange(redacted)"
}

private fun sameWireTarget(left: HttpUrl?, right: HttpUrl): Boolean =
    left != null && left.scheme == right.scheme && left.host == right.host &&
        left.port == right.port && left.encodedPath == right.encodedPath &&
        left.encodedQuery == right.encodedQuery
