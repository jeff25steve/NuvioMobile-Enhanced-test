package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class DecoderPriorityFallbackTest {

    @Test
    fun audioFailureChangesOnlyAudioRendererPriority() {
        val fallback = decoderPriorityFallbackForRendererFailure(
            failedRendererType = C.TRACK_TYPE_AUDIO,
            configuredVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            activeVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            audioSelection = selectAudioRendererPriority(false, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, null),
            audioFallbackAlreadyAttempted = false,
            isDecoderFailure = true,
        )

        assertEquals(
            RendererDecoderPriorityFallback(
                trackType = C.TRACK_TYPE_AUDIO,
                priority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
            ),
            fallback,
        )
    }

    @Test
    fun videoFailureChangesOnlyVideoRendererPriority() {
        val fallback = decoderPriorityFallbackForRendererFailure(
            failedRendererType = C.TRACK_TYPE_VIDEO,
            configuredVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            activeVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            audioSelection = selectAudioRendererPriority(false, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, null),
            audioFallbackAlreadyAttempted = false,
            isDecoderFailure = true,
        )

        assertEquals(
            RendererDecoderPriorityFallback(
                trackType = C.TRACK_TYPE_VIDEO,
                priority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
            ),
            fallback,
        )
    }

    @Test
    fun unknownRendererDoesNotChangeEitherTrackPriority() {
        assertNull(
            decoderPriorityFallbackForRendererFailure(
                failedRendererType = C.TRACK_TYPE_UNKNOWN,
                configuredVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                activeVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                audioSelection = selectAudioRendererPriority(false, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, null),
                audioFallbackAlreadyAttempted = false,
                isDecoderFailure = true,
            ),
        )
    }

    @Test
    fun nonDecoderFailureDoesNotChangeEitherTrackPriority() {
        assertNull(
            decoderPriorityFallbackForRendererFailure(
                failedRendererType = C.TRACK_TYPE_AUDIO,
                configuredVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                activeVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                audioSelection = selectAudioRendererPriority(false, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, null),
                audioFallbackAlreadyAttempted = false,
                isDecoderFailure = false,
            ),
        )
    }

    @Test
    fun alreadyOverriddenTrackCannotConsumeAnotherFallback() {
        assertNull(
            decoderPriorityFallbackForRendererFailure(
                failedRendererType = C.TRACK_TYPE_AUDIO,
                configuredVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                activeVideoPriority = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                audioSelection = selectAudioRendererPriority(false, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER),
                audioFallbackAlreadyAttempted = true,
                isDecoderFailure = true,
            ),
        )
    }

    private val on = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    private val prefer = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER

    private fun fallback(selection: AudioRendererSelection, alreadyRetried: Boolean = false, track: Int = C.TRACK_TYPE_AUDIO) =
        decoderPriorityFallbackForRendererFailure(track, on, on, selection, alreadyRetried, true)

    @Test
    fun bluetoothToSpeakerUsesActualFailedRendererNotCurrentRoute() {
        val built = selectAudioRendererPriority(true, on, null)
        assertEquals(prefer, built.activePriority)
        assertEquals(on, selectAudioRendererPriority(false, on, null).activePriority)
        assertEquals(RendererDecoderPriorityFallback(C.TRACK_TYPE_AUDIO, on), fallback(built))
    }

    @Test
    fun speakerToBluetoothUsesActualFailedRendererNotCurrentRoute() {
        val built = selectAudioRendererPriority(false, on, null)
        assertEquals(on, built.activePriority)
        assertEquals(prefer, selectAudioRendererPriority(true, on, null).activePriority)
        assertEquals(RendererDecoderPriorityFallback(C.TRACK_TYPE_AUDIO, prefer), fallback(built))
    }

    @Test
    fun routeChangeAfterOverrideCannotConsumeAnotherAudioFallback() {
        val rebuilt = selectAudioRendererPriority(true, on, prefer)
        assertEquals(rebuilt.configuredPriority, rebuilt.activePriority)
        assertNull(fallback(rebuilt, alreadyRetried = true))
        // Two error callbacks before Compose rebuild the player must not consume two retries.
        assertNull(fallback(selectAudioRendererPriority(false, on, null), alreadyRetried = true))
    }

    @Test
    fun videoFallbackIsStillIndependentAfterAudioRetry() {
        val rebuiltAudio = selectAudioRendererPriority(true, on, prefer)
        assertEquals(RendererDecoderPriorityFallback(C.TRACK_TYPE_VIDEO, prefer),
            fallback(rebuiltAudio, alreadyRetried = true, track = C.TRACK_TYPE_VIDEO))
    }

    @Test
    fun scheduledAudioRebuildConsumesDuplicateOldPlayerErrorButNotNewPlayerFailure() {
        val oldPlayer = AudioDecoderRecoveryGate()
        assertFalse(oldPlayer.shouldIgnore(C.TRACK_TYPE_AUDIO, true))
        oldPlayer.markScheduled(C.TRACK_TYPE_VIDEO)
        assertFalse(oldPlayer.shouldIgnore(C.TRACK_TYPE_AUDIO, true))
        oldPlayer.markScheduled(C.TRACK_TYPE_AUDIO)
        assertTrue(oldPlayer.shouldIgnore(C.TRACK_TYPE_AUDIO, true))
        assertFalse(oldPlayer.shouldIgnore(C.TRACK_TYPE_VIDEO, true))
        assertFalse(oldPlayer.shouldIgnore(C.TRACK_TYPE_AUDIO, false))
        val newPlayer = AudioDecoderRecoveryGate()
        assertFalse(newPlayer.shouldIgnore(C.TRACK_TYPE_AUDIO, true))
    }
}
