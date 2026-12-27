package com.nuvio.app.features.player

import androidx.media3.common.C
import java.lang.reflect.Method

internal data class ExoFfmpegAudioOutputSnapshot(
    val active: Boolean,
    val decoderName: String?,
    val channelCount: Int,
    val sampleRate: Int,
    val pcmEncoding: Int,
    val outputTelemetryAvailable: Boolean,
)

/**
 * The optional decoder AAR telemetry API is fixed for a runtime class. Discover its methods
 * once per ExoPlayer instead of throwing missing-method exceptions on every UI snapshot.
 * Values are still read from the current renderer every time (format changes are observable).
 */
internal class FfmpegAudioOutputTelemetry(
    private val findMethod: (Class<*>, String) -> Method = { type, name -> type.getMethod(name) },
) {
    private var rendererClass: Class<*>? = null
    private val methods = mutableMapOf<String, Method?>()

    private fun method(type: Class<*>, name: String): Method? {
        if (methods.containsKey(name)) return methods[name]
        return try {
            findMethod(type, name).also { methods[name] = it }
        } catch (_: NoSuchMethodException) {
            methods[name] = null
            null
        } catch (_: Throwable) {
            // Other lookup failures need not be permanent: keep the old fail-soft fallback,
            // but allow the next snapshot to retry rather than poisoning the method cache.
            null
        }
    }

    fun snapshot(renderer: Any?, active: Boolean): ExoFfmpegAudioOutputSnapshot {
        if (!active || renderer == null) {
            return ExoFfmpegAudioOutputSnapshot(false, null, 0, 0, C.ENCODING_INVALID, false)
        }
        val type = renderer.javaClass
        if (rendererClass !== type) {
            rendererClass = type
            methods.clear()
        }
        // Preserve the legacy capability check and getter order, including a
        // same-snapshot retry when a lookup fails transiently rather than
        // proving the method absent. Successful/absent lookups are memoized.
        val outputTelemetryAvailable =
            method(type, "getActiveOutputChannelCount") != null &&
                method(type, "getActiveOutputSampleRate") != null

        fun intValue(name: String): Int =
            runCatching { method(type, name)?.invoke(renderer) as? Int ?: 0 }.getOrDefault(0)

        return ExoFfmpegAudioOutputSnapshot(
            active = true,
            decoderName = runCatching { method(type, "getActiveDecoderName")?.invoke(renderer) as? String }.getOrNull(),
            channelCount = intValue("getActiveOutputChannelCount"),
            sampleRate = intValue("getActiveOutputSampleRate"),
            pcmEncoding = intValue("getActiveOutputEncoding").takeIf { it != 0 } ?: C.ENCODING_INVALID,
            outputTelemetryAvailable = outputTelemetryAvailable,
        )
    }
}
