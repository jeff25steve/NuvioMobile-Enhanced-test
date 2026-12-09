package com.nuvio.app.features.player

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSession
import androidx.media3.exoplayer.drm.DrmSessionEventListener
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.extractor.mp4.PsshAtomUtil
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.io.encoding.Base64

/**
 * ClearKey DRM for a stream whose add-on hands out the keys (`behaviorHints.clearKeys`): the
 * license is answered locally, so there is no license server and no proxy.
 *
 * Every audio and video format gets the same ClearKey init data for all known key ids. The local
 * JWK response contains every supplied key, so a single DRM session can serve all those tracks.
 * This manager also supplies common-system PSSH when a source has no usable ClearKey init data.
 * AndroidX documents ClearKey CENC for DASH (API 21+); the custom HLS and standalone MP4 routes
 * still require device validation and are not claimed as generally supported Media3 formats.
 * Text and image tracks are left as they are: their renderers take no DRM.
 */
@OptIn(UnstableApi::class)
internal class ClearKeyDrmSessionManager(clearKeys: String) : DrmSessionManager {

    private val pairs: List<Pair<ByteArray, ByteArray>> = parsePairs(clearKeys).also {
        require(it.isNotEmpty()) { "ClearKey stream contains no valid 128-bit key pairs" }
    }

    private val delegate: DrmSessionManager = DefaultDrmSessionManager.Builder()
        .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
        .setMultiSession(false)
        .build(LocalMediaDrmCallback(licenseResponse(pairs).toByteArray(Charsets.UTF_8)))

    // Common-system PSSH, as Media3 builds from an MPD default_KID: the one the ClearKey CDM reads.
    private val schemeData = DrmInitData.SchemeData(
        C.COMMON_PSSH_UUID,
        MimeTypes.VIDEO_MP4,
        PsshAtomUtil.buildPsshAtom(
            C.COMMON_PSSH_UUID,
            pairs.map { (kid, _) -> ByteBuffer.wrap(kid).let { UUID(it.long, it.long) } }.toTypedArray(),
            /* data= */ null
        )
    )

    override fun prepare() = delegate.prepare()

    override fun release() = delegate.release()

    override fun setPlayer(playbackLooper: Looper, playerId: PlayerId) =
        delegate.setPlayer(playbackLooper, playerId)

    override fun preacquireSession(
        eventDispatcher: DrmSessionEventListener.EventDispatcher?,
        format: Format
    ): DrmSessionManager.DrmSessionReference {
        if (!isSupportedClearKeySchemeType(format.drmInitData?.schemeType)) {
            return DrmSessionManager.DrmSessionReference.EMPTY
        }
        return delegate.preacquireSession(eventDispatcher, format.withClearKey())
    }

    override fun acquireSession(
        eventDispatcher: DrmSessionEventListener.EventDispatcher?,
        format: Format
    ): DrmSession? {
        if (!isSupportedClearKeySchemeType(format.drmInitData?.schemeType)) return null
        return delegate.acquireSession(eventDispatcher, format.withClearKey())
    }

    override fun getCryptoType(format: Format): Int {
        if (!isSupportedClearKeySchemeType(format.drmInitData?.schemeType)) {
            return C.CRYPTO_TYPE_UNSUPPORTED
        }
        return delegate.getCryptoType(format.withClearKey())
    }

    private fun Format.withClearKey(): Format {
        val protectedTrack = drmInitData != null ||
            MimeTypes.isVideo(sampleMimeType) || MimeTypes.isAudio(sampleMimeType)
        if (!protectedTrack) return this
        // ClearKey support in Media3 DASH is specified for CENC only. Do not rely on the
        // generic MediaDrm scheme check, which also accepts CBCS on supported API levels.
        val initData = DrmInitData(drmInitData?.schemeType ?: C.CENC_TYPE_cenc, schemeData)
        return buildUpon().setDrmInitData(initData).build()
    }

    companion object {
        private val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        /** The W3C ClearKey JSON Web Key set the CDM takes as the license. */
        internal fun licenseResponse(pairs: List<Pair<ByteArray, ByteArray>>): String =
            pairs.joinToString(",", prefix = "{\"keys\":[", postfix = "],\"type\":\"temporary\"}") { (kid, key) ->
                "{\"kty\":\"oct\",\"kid\":\"${base64Url.encode(kid)}\",\"k\":\"${base64Url.encode(key)}\"}"
            }

        private fun parsePairs(value: String): List<Pair<ByteArray, ByteArray>> =
            value.split(',').mapNotNull { pair ->
                val separator = pair.indexOf(':')
                if (separator <= 0 || separator == pair.lastIndex) return@mapNotNull null
                val kid = pair.substring(0, separator)
                val key = pair.substring(separator + 1)
                if (kid.length != 32 || key.length != 32 ||
                    !kid.all { it.digitToIntOrNull(16) != null } ||
                    !key.all { it.digitToIntOrNull(16) != null }
                ) {
                    null
                } else {
                    kid.hexBytes() to key.hexBytes()
                }
            }.distinctBy { (kid, _) -> kid.toList() }

        private fun String.hexBytes(): ByteArray = ByteArray(length / 2) { index ->
            substring(2 * index, 2 * index + 2).toInt(16).toByte()
        }
    }
}


/** Media3 documents ClearKey for DASH CENC; generic CBCS MediaDrm support is not sufficient. */
internal fun isSupportedClearKeySchemeType(schemeType: String?): Boolean =
    schemeType == null || schemeType == C.CENC_TYPE_cenc
