package com.nuvio.app.features.player

import android.content.Context
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioFocusRequestCompat
import androidx.media3.common.audio.AudioManagerCompat
import androidx.media3.common.util.UnstableApi

internal val playbackAudioAttributes: AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
    .build()

/** Tracks whether a transient interruption may resume playback after focus returns. */
internal class AudioFocusResumePolicy {
    private var resumeOnGain = false

    fun onTransientLoss(wasPlaying: Boolean) {
        resumeOnGain = resumeOnGain || wasPlaying
    }

    fun onUserPause() {
        resumeOnGain = false
    }

    /** A route-loss pause is terminal for any deferred focus-resume intent. */
    fun onExoPause(reason: Int) {
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) onUserPause()
    }

    fun consumeResumeOnGain(): Boolean {
        val shouldResume = resumeOnGain
        resumeOnGain = false
        return shouldResume
    }

    fun reset() {
        resumeOnGain = false
    }
}

/**
 * Requests audio focus when playback starts so other apps pause. A denied request (e.g. while a
 * call holds focus) doesn't stop playback. Pauses on focus loss and resumes after a transient loss
 * only when the user has not manually paused in the meantime. Ducking is left to the system.
 */
@OptIn(UnstableApi::class)
internal class PlayerAudioFocus(
    context: Context,
    private val playWhenReady: () -> Boolean,
    private val pause: () -> Unit,
    private val resume: () -> Unit,
) {
    private val audioManager = AudioManagerCompat.getAudioManager(context)
    private var hasFocus = false
    private val resumePolicy = AudioFocusResumePolicy()

    private val request = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
        .setAudioAttributes(playbackAudioAttributes)
        .setOnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    hasFocus = true
                    if (resumePolicy.consumeResumeOnGain()) resume()
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    abandon()
                    pause()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    resumePolicy.onTransientLoss(playWhenReady())
                    hasFocus = false
                    pause()
                }
            }
        }
        .build()

    fun request() {
        resumePolicy.reset()
        if (hasFocus) return
        hasFocus = AudioManagerCompat.requestAudioFocus(audioManager, request) ==
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    /** Clears an automatic-resume request when the user explicitly pauses playback. */
    fun onUserPause() {
        resumePolicy.onUserPause()
    }

    /** Ignore ordinary pause notifications from our own transient focus callback. */
    fun onExoPause(reason: Int) {
        resumePolicy.onExoPause(reason)
    }

    fun abandon() {
        hasFocus = false
        resumePolicy.reset()
        AudioManagerCompat.abandonAudioFocusRequest(audioManager, request)
    }
}
