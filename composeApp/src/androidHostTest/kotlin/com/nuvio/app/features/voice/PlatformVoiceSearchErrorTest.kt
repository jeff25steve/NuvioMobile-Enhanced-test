package com.nuvio.app.features.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformVoiceSearchErrorTest {
    @Test
    fun mapsNoSpeechAndPermissionErrorsPrecisely() {
        assertEquals(VoiceSearchPlatformError.NoSpeech, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(VoiceSearchPlatformError.NoSpeech, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals(VoiceSearchPlatformError.PermissionDenied, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
    }

    @Test
    fun mapsRecognizerThrottlingToBusy() {
        assertEquals(VoiceSearchPlatformError.RecognizerBusy, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertEquals(VoiceSearchPlatformError.RecognizerBusy, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_TOO_MANY_REQUESTS))
    }

    @Test
    fun distinguishesUnsupportedLanguageFromRecognizerFailure() {
        assertEquals(VoiceSearchPlatformError.LanguageUnavailable, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
        assertEquals(VoiceSearchPlatformError.LanguageUnavailable, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
    }

    @Test
    fun mapsServiceFailuresAndUnknownFutureCodesSafely() {
        assertEquals(VoiceSearchPlatformError.OnDeviceUnavailable, mapAndroidVoiceSearchError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED))
        assertEquals(VoiceSearchPlatformError.Unknown, mapAndroidVoiceSearchError(Int.MAX_VALUE))
    }
}
