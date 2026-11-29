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

    @Test
    fun unsupportedSupportCheckFallsBackToOnDeviceRecognition() {
        assertEquals(
            true,
            shouldFallbackToAndroidRecognitionWithoutSupportCheck(
                SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT,
            ),
        )
        assertEquals(
            false,
            shouldFallbackToAndroidRecognitionWithoutSupportCheck(
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            ),
        )
    }

    @Test
    fun localeSelectionPrefersExactAndNeutralModels() {
        assertEquals(
            "en-GB",
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US", "en-GB"),
                "en-GB",
            ),
        )
        assertEquals(
            "en",
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US", "en", "en-AU"),
                "en-GB",
            ),
        )
    }

    @Test
    fun localeSelectionDoesNotDependOnRegionalListOrder() {
        assertEquals(
            null,
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US", "en-AU"),
                "en-GB",
            ),
        )
        assertEquals(
            null,
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("fr-FR", "de-DE"),
                "en-GB",
            ),
        )
    }

    @Test
    fun localeSelectionAllowsOnlyOneUnambiguousRegionalFallback() {
        assertEquals(
            "en-US",
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US"),
                "en-GB",
            ),
        )
    }
}
