@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MimeTypes
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileRepository
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.nuvio.app.features.streams.StreamSubtitle
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A native external ASS overlay remains selected independently of Exo's text track state.
 * Retire it before choosing a different subtitle renderer, but keep ASS-to-ASS replacement
 * continuous until the next native script is ready.
 */
internal fun useNativeAssAddonSubtitleRoute(
    mimeType: String,
    clearNativeExternal: () -> Unit,
): Boolean {
    if (mimeType == MimeTypes.TEXT_SSA) return true
    clearNativeExternal()
    return false
}

private const val SUBTITLE_SCHEME = "nuvio-subtitle"
private const val SUBTITLE_AUTHORITY = "external-v1"
private const val MAX_SUBTITLE_URL_BYTES = 16_384

/**
 * One active marked subtitle configuration belongs to one admitted playback
 * source/factory. Keep its exact original URI locally, not in the opaque token,
 * logs, a process-wide registry or a persistent key. Revoke on replacement or
 * source disposal; a retired authority cannot mint or resolve any route.
 */
internal class SubtitleRouteAuthority(
    private val ownerFence: (() -> Unit) -> Boolean = { action -> action(); true },
) {
    private data class Provenance(val finalUri: Uri, val strongETag: String) {
        override fun toString(): String = "SubtitleRouteProvenance"
    }
    private data class Selection(
        val marker: Uri,
        val original: Uri,
        var provenance: Provenance? = null,
        var latestResponseHasProof: Boolean = false,
        var ambiguousValidator: Boolean = false,
    ) {
        override fun toString(): String = "SubtitleRouteSelection"
    }

    internal data class Target(val original: Uri, val requestUri: Uri, val useSubtitleHeaders: Boolean) {
        override fun toString(): String = "SubtitleRouteTarget"
    }

    private val lock = Any()
    private var selection: Selection? = null
    private var disposed = false
    private var ownerRevoked = false

    /** Owner fence is entered before the local lock; never hold either across network I/O. */
    private fun <T> readCurrent(block: () -> T): T? {
        var result: T? = null
        if (!ownerFence {
                result = synchronized(lock) {
                    if (disposed || ownerRevoked) null else block()
                }
            }) {
            synchronized(lock) {
                ownerRevoked = true
                selection = null
            }
            return null
        }
        return result
    }

    fun mark(url: String): Uri? {
        val original = validatedSubtitleHttpUri(url) ?: return null
        return readCurrent {
            selection?.takeIf { it.original == original }?.marker ?: Uri.Builder()
                .scheme(SUBTITLE_SCHEME).authority(SUBTITLE_AUTHORITY)
                .appendQueryParameter("token", UUID.randomUUID().toString()).build().also {
                    selection = Selection(it, original)
                }
        }
    }

    fun isSourceLive(): Boolean = synchronized(lock) { !disposed }

    fun resolve(marker: Uri): Uri? = readCurrent {
        selection?.takeIf { it.marker == marker }?.original
    }

    /**
     * A validator is scoped to the exact response that supplied it. When a
     * subtitle initially redirected to a different CDN, resume the exact
     * previously observed final URI without provider credentials. Never
     * send that validator to the original origin or a different resource.
     */
    fun resolveTarget(marker: Uri, strongValidator: String?): Target? = readCurrent {
        val current = selection?.takeIf { it.marker == marker } ?: return@readCurrent null
        if (strongValidator == null) {
            Target(current.original, current.original, useSubtitleHeaders = true)
        } else {
            val proof = current.provenance?.takeIf {
                current.latestResponseHasProof && !current.ambiguousValidator && it.strongETag == strongValidator
            } ?: return@readCurrent null
            Target(current.original, proof.finalUri, useSubtitleHeaders = sameSubtitleOrigin(current.original, proof.finalUri))
        }
    }

    fun recordOpenedResponse(marker: Uri, finalUri: Uri?, headers: Map<String, List<String>>) = readCurrent {
        val current = selection?.takeIf { it.marker == marker } ?: return@readCurrent
        val validator = headers.entries.filter { it.key.equals("ETag", ignoreCase = true) }
            .flatMap { it.value }.singleOrNull()?.takeIf(::isStrongSubtitleValidator)
        val final = finalUri?.toString()?.let(::validatedSubtitleHttpUri)
        current.latestResponseHasProof = validator != null && final != null
        if (validator != null && final != null) {
            val previous = current.provenance
            if (previous != null && previous.finalUri != final) {
                // A later response at any different target makes conditional ownership
                // ambiguous, even if validators differ now and recur only in a future response.
                // Keep the latch until the actual subtitle configuration is replaced.
                current.ambiguousValidator = true
            }
            current.provenance = Provenance(final, validator)
        }
    }

    fun retainOnly(configurations: List<Uri>) = synchronized(lock) {
        // Clearing or retaining an already-minted URI cannot admit new authority.
        // Ordinary media item updates need not acquire the owner fence.
        if (selection?.marker !in configurations) selection = null
    }

    fun retire() = synchronized(lock) {
        disposed = true
        selection = null
    }
}

/** Capture once; none of these branches can admit a replacement account/profile. */
internal fun capturePlaybackSubtitleOwnerFence(): (() -> Unit) -> Boolean {
    val profileId = ProfileRepository.activeProfileId
    val revision = ProfileRepository.profileSettingsRevocations.value
    val metadataOwner = captureMetadataAccessOwner()
    val openLease = if (metadataOwner == null) AuthRepository.captureOpenSessionLease() else null
    val profileOwner = ProfileRepository.captureProfileSettingsOwner(profileId)
    val locallyUnauthenticated = AuthRepository.state.value == AuthState.Unauthenticated

    fun sameProfile(): Boolean =
        ProfileRepository.activeProfileId == profileId && ProfileRepository.profileSettingsRevocations.value == revision

    return { action ->
        if (!sameProfile()) false
        else if (metadataOwner != null) {
            metadataOwner.readIfCurrent { if (sameProfile()) { action(); true } else false } == true
        } else if (openLease != null && profileOwner != null) {
            var ran = false
            AuthRepository.runIfOpenSessionLeaseCurrent(openLease) {
                ProfileRepository.runIfCurrentSettingsOwner(profileOwner) {
                    if (sameProfile()) { action(); ran = true }
                }
            }
            ran
        } else if (locallyUnauthenticated && profileOwner != null) {
            ProfileRepository.runIfCurrentSettingsOwner(profileOwner) {
                if (sameProfile() && AuthRepository.state.value == AuthState.Unauthenticated) {
                    action()
                    true
                } else false
            } == true
        } else false
    }
}

private fun sameSubtitleOrigin(a: Uri, b: Uri): Boolean {
    val left = a.toString().toHttpUrlOrNull() ?: return false
    val right = b.toString().toHttpUrlOrNull() ?: return false
    return left.scheme == right.scheme && left.host == right.host && left.port == right.port
}

internal fun validatedSubtitleHttpUri(url: String): Uri? {
    if (url.length !in 1..MAX_SUBTITLE_URL_BYTES ||
        url.encodeToByteArray().size > MAX_SUBTITLE_URL_BYTES ||
        url.any { it.code < 0x20 || it.code == 0x7F }
    ) return null
    val uri = Uri.parse(url)
    if (!uri.isHierarchical || uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https") ||
        uri.host.isNullOrBlank() || url.toHttpUrlOrNull() == null
    ) return null
    // Validate with the actual HTTP parser, but restore the exact original URI
    // including signed query spelling/order and fragment.
    return uri
}

/**
 * Track id for an addon subtitle attached as a sideloaded track. libass (AssHandler) pairs the
 * selected track (`"1:" + id`) with the track it renders (`id`), so a sideloaded track without an
 * id is never rendered. Same scheme as NuvioTV's `buildAddonSubtitleTrackId`.
 */
internal fun addonSubtitleTrackId(url: String): String =
    "nuvio_addon_subtitle:${url.hashCode().toUInt().toString(16)}"

private val RESERVED_SUBTITLE_HEADERS = setOf(
    "range", "if-range", "icy-metadata", "host", "connection", "accept-encoding",
    "content-length", "transfer-encoding", "proxy-authorization", "proxy-connection",
    "te", "trailer", "upgrade",
)

private fun validSubtitleHeaderName(name: String): Boolean =
    name.isNotEmpty() && name.all {
        it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '$' || it in "!#%&'*+-.^`_|~"
    }

private fun validSubtitleHeaderValue(value: String): Boolean =
    value.isNotEmpty() && value.all { it == '\t' || it in ' '..'~' }

private fun isStrongSubtitleValidator(value: String): Boolean =
    value.length in 2..1024 && value.first() == '"' && value.last() == '"' && validSubtitleHeaderValue(value)

private fun subtitleRequestValidator(dataSpec: DataSpec): String? {
    val values = dataSpec.httpRequestHeaders.entries.filter { it.key.equals("If-Range", ignoreCase = true) }
        .map { it.value }
    if (values.isEmpty()) return null
    return values.singleOrNull()?.takeIf { dataSpec.position > 0L && isStrongSubtitleValidator(it) }
        ?: throw IOException("Invalid subtitle retry validator")
}

private fun subtitleRequestHeaders(
    dataSpec: DataSpec,
    subtitle: StreamSubtitle?,
    validator: String?,
): Map<String, String> = buildMap {
    // ProgressiveMediaPeriod may attach a strong If-Range validator on a retry.
    // Preserve only this validator and its fixed ICY request header, never arbitrary
    // inherited request headers. Range itself is generated from position/length.
    validator?.let { put("If-Range", it) }
    if (dataSpec.httpRequestHeaders.entries.any { it.key.equals("Icy-MetaData", true) && it.value == "1" }) {
        put("Icy-MetaData", "1")
    }
    subtitle?.headers.orEmpty().forEach { (name, value) ->
        if (validSubtitleHeaderName(name) && validSubtitleHeaderValue(value) &&
            name.lowercase(Locale.ROOT) !in RESERVED_SUBTITLE_HEADERS
        ) put(name, value)
    }
}

/**
 * Loads marked addon subtitles without the stream's request headers (e.g. its `Authorization`)
 * and response header overrides, like NuvioTV's subtitle download path. Headers a stream declared
 * for its own subtitles are still applied by URL. Everything else goes to [media].
 */
internal class SubtitleRoutingDataSourceFactory(
    private val media: DataSource.Factory,
    private val subtitles: DataSource.Factory,
    private val authority: SubtitleRouteAuthority? = null,
    private val externalSubtitlesProvider: () -> List<StreamSubtitle> = { emptyList() },
) : DataSource.Factory {
    override fun createDataSource(): DataSource = SubtitleRoutingDataSource(media, subtitles, authority, externalSubtitlesProvider)
}

internal fun subtitleDataSourceFactory(context: Context): DataSource.Factory {
    // Ordinary media playback never initializes the subtitle-only client.
    val factory by lazy { DefaultDataSource.Factory(context, PlayerPlaybackNetworking.createSubtitleHttpDataSourceFactory()) }
    return DataSource.Factory { factory.createDataSource() }
}

private class SubtitleRoutingDataSource(
    private val media: DataSource.Factory,
    private val subtitles: DataSource.Factory,
    private val authority: SubtitleRouteAuthority?,
    private val externalSubtitlesProvider: () -> List<StreamSubtitle>,
) : DataSource {
    private val transferListeners = mutableListOf<TransferListener>()
    private var active: DataSource? = null
    private var activeSubtitleMarker: Uri? = null
    private var mediaSource: DataSource? = null
    private var subtitleSource: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        if (transferListener in transferListeners) return
        transferListeners += transferListener
        mediaSource?.addTransferListener(transferListener)
        subtitleSource?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val isSubtitle = dataSpec.uri.scheme.equals(SUBTITLE_SCHEME, ignoreCase = true)
        val effectiveSpec = if (isSubtitle) {
            if (dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET || dataSpec.httpBody != null) {
                throw IOException("Invalid subtitle request method")
            }
            val validator = subtitleRequestValidator(dataSpec)
            val target = authority?.resolveTarget(dataSpec.uri, validator)
                ?: throw IOException("Invalid, retired or unproven subtitle route")
            val subtitle = if (target.useSubtitleHeaders) {
                externalSubtitlesProvider().firstOrNull { it.url == target.original.toString() }
            } else null
            dataSpec.buildUpon().setUri(target.requestUri)
                .setHttpRequestHeaders(subtitleRequestHeaders(dataSpec, subtitle, validator)).build()
        } else dataSpec
        // Reuse the ordinary media DataSource across successive chunk opens,
        // and create the independent subtitle delegate only on its first use.
        val source = if (isSubtitle) {
            subtitleSource ?: subtitles.createDataSource().also {
                transferListeners.forEach(it::addTransferListener)
                subtitleSource = it
            }
        } else {
            mediaSource ?: media.createDataSource().also {
                transferListeners.forEach(it::addTransferListener)
                mediaSource = it
            }
        }
        active = source
        activeSubtitleMarker = dataSpec.uri.takeIf { isSubtitle }
        checkSubtitleAdmission()
        val length = source.open(effectiveSpec)
        checkSubtitleAdmission()
        activeSubtitleMarker?.let { authority?.recordOpenedResponse(it, source.uri, source.responseHeaders) }
        return length
    }

    private fun checkSubtitleAdmission() {
        val marker = activeSubtitleMarker ?: return
        if (authority?.resolve(marker) == null) throw InterruptedIOException("Subtitle selection retired")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        checkSubtitleAdmission()
        val read = checkNotNull(active) { "read before open" }.read(buffer, offset, length)
        checkSubtitleAdmission()
        return read
    }

    // Keep signed transport URLs out of Media3's extractor/load metadata and
    // outer logging. The actual HTTP delegate alone receives the restored URL.
    override fun getUri(): Uri? = activeSubtitleMarker ?: active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            active?.close()
        } finally {
            active = null
            activeSubtitleMarker = null
        }
    }
}
