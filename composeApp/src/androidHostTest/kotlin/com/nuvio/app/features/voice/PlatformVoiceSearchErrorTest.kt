package com.nuvio.app.features.voice

import android.speech.SpeechRecognizer
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformVoiceSearchErrorTest {
    @Test
    fun contextualBiasingPhrasesAreSanitizedAndDeduplicated() {
        assertEquals(
            listOf("The Matrix", "The Office"),
            sanitizeAndroidVoiceSearchBiasingPhrases(
                listOf(" The Matrix ", "The Matrix!", "The Office", "", "x".repeat(81)),
            ),
        )
    }

    @Test
    fun contextualBiasingIsOnlyAppliedWhenApiAndPhraseRequirementsAreMet() {
        assertEquals(false, shouldApplyAndroidVoiceSearchBiasingPhrases(32, listOf("The Matrix")))
        assertEquals(false, shouldApplyAndroidVoiceSearchBiasingPhrases(33, emptyList()))
        assertEquals(true, shouldApplyAndroidVoiceSearchBiasingPhrases(33, listOf("The Matrix")))
    }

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

    @Test
    fun installedLanguageTakesPrecedenceOverPendingOrDownloadableCopies() {
        assertEquals(
            AndroidVoiceSearchLanguageAvailability.Installed("en-GB"),
            resolveAndroidVoiceSearchLanguageAvailability(
                installedLanguages = listOf("en-GB"),
                pendingLanguages = listOf("en-GB"),
                downloadableLanguages = listOf("en-GB"),
                requestedTag = "en-GB",
            ),
        )
    }

    @Test
    fun pendingLanguageIsReportedAsScheduledInsteadOfUnavailable() {
        assertEquals(
            AndroidVoiceSearchLanguageAvailability.PendingDownload("en-GB"),
            resolveAndroidVoiceSearchLanguageAvailability(
                installedLanguages = emptyList(),
                pendingLanguages = listOf("en-GB"),
                downloadableLanguages = emptyList(),
                requestedTag = "en-GB",
            ),
        )
    }

    @Test
    fun supportedButMissingLanguageIsMarkedDownloadable() {
        assertEquals(
            AndroidVoiceSearchLanguageAvailability.Downloadable("en-GB"),
            resolveAndroidVoiceSearchLanguageAvailability(
                installedLanguages = emptyList(),
                pendingLanguages = emptyList(),
                downloadableLanguages = listOf("en-GB"),
                requestedTag = "en-GB",
            ),
        )
    }

    @Test
    fun unsupportedLanguageIsNotSelectedFromOtherRegionalVariants() {
        assertEquals(
            AndroidVoiceSearchLanguageAvailability.Unsupported,
            resolveAndroidVoiceSearchLanguageAvailability(
                installedLanguages = listOf("en-US", "en-AU"),
                pendingLanguages = emptyList(),
                downloadableLanguages = emptyList(),
                requestedTag = "en-GB",
            ),
        )
    }

    @Test
    fun usesRequestOnlyModelDownloadApiOnAndroid13() {
        assertEquals(
            AndroidVoiceSearchModelDownloadApi.Unavailable,
            androidVoiceSearchModelDownloadApi(32),
        )
        assertEquals(
            AndroidVoiceSearchModelDownloadApi.RequestOnly,
            androidVoiceSearchModelDownloadApi(33),
        )
        assertEquals(
            AndroidVoiceSearchModelDownloadApi.WithProgressCallbacks,
            androidVoiceSearchModelDownloadApi(34),
        )
        assertEquals(
            AndroidVoiceSearchModelDownloadApi.WithProgressCallbacks,
            androidVoiceSearchModelDownloadApi(37),
        )
    }

    @Test
    fun mapsPermissionRevokedDuringRecognitionStartToPermissionError() {
        assertEquals(
            VoiceSearchPlatformError.PermissionDenied,
            mapAndroidVoiceSearchStartFailure(SecurityException("permission revoked")),
        )
        assertEquals(
            VoiceSearchPlatformError.OnDeviceUnavailable,
            mapAndroidVoiceSearchStartFailure(IllegalStateException("service unavailable")),
        )
    }

    @Test
    fun missingDownloadEventSupportFallsBackToRequestOnlyModelDownload() {
        assertEquals(
            true,
            shouldFallbackToRequestOnlyAndroidModelDownload(
                SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS,
            ),
        )
        assertEquals(
            false,
            shouldFallbackToRequestOnlyAndroidModelDownload(
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
            ),
        )
    }
    @Test
    fun languageHintOrderKeepsIrishEnglishAndBritishEnglishAheadOfUs() {
        assertEquals(
            listOf("en-IE", "en-GB", "en-US", "en-AU"),
            androidVoiceSearchLanguageHints(Locale.forLanguageTag("en-IE")),
        )
        assertEquals(
            listOf("en-GB", "en-IE", "en-US", "en-AU"),
            androidVoiceSearchLanguageHints(Locale.forLanguageTag("en-GB")),
        )
    }

}
