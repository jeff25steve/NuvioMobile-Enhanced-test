package com.nuvio.app.features.audiosync

/** Receives the player's own decoded audio (mono) as it is handed to the audio output. */
internal interface PlaybackPcmListener {
    /** Cheap gate used before touching decoded buffers on the playback thread. */
    fun isPlaybackPcmActive(): Boolean

    /** Cheap check made per buffer; [mediaTimeUs] is where the buffer starts on the media timeline. */
    fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean

    /** [mono] is only valid during the call. */
    fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long)
}

/** A PCM target tied to the exact media source owned by one player session. */
internal interface AudioSyncPcmTarget : PlaybackPcmListener

internal data class AudioSyncPcmRoute(
    val target: AudioSyncPcmTarget,
    val sessionKey: Any,
)

/**
 * Routes PCM only to the controller attached to the exact ExoPlayer instance that owns the sink.
 * A media URL is not a session identity: a player can be rebuilt while replaying the same URL.
 */
internal class AudioSyncPcmRouter(
    private val activeRoute: () -> AudioSyncPcmRoute?,
) {
    fun listenerFor(sessionKey: Any): PlaybackPcmListener = object : PlaybackPcmListener {
        private fun current(): AudioSyncPcmTarget? =
            activeRoute()?.takeIf { it.sessionKey === sessionKey }?.target

        override fun isPlaybackPcmActive(): Boolean =
            current()?.isPlaybackPcmActive() == true

        override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean =
            current()?.wantsPlaybackPcm(mediaTimeUs, durationUs) == true

        override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
            current()?.onPlaybackPcm(mono, frames, sampleRate, mediaTimeUs)
        }
    }
}

