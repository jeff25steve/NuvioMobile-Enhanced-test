package com.nuvio.app.features.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformVoiceSearchErrorTest {

    @Test
    fun confidenceScoresRemainAttachedToTheirOriginalTranscriptIndexes() {
        val mapped = mapAndroidVoiceSearchAlternatives(
            transcripts = listOf("The Matrix", "", "The Matrix"),
            confidenceScores = floatArrayOf(0.20f, 0.50f, 0.99f),
        )

        assertEquals(0.20f, mapped[0].confidence)
        assertEquals(0.50f, mapped[1].confidence)
        assertEquals(0.99f, mapped[2].confidence)
    }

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
    fun irishEnglishUsesBritishEnglishOnlyWhenExactIrishModelIsUnavailable() {
        assertEquals(
            "en-IE",
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US", "en-GB", "en-IE"),
                "en-IE",
            ),
        )
        assertEquals(
            "en-GB",
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US", "en-GB"),
                "en-IE",
            ),
        )
        assertEquals(
            "en-US",
            chooseMatchingAndroidVoiceSearchLanguage(
                listOf("en-US"),
                "en-IE",
            ),
        )
    }

    @Test
    fun onlyAConfirmedLocaleCompatibleWithTheCurrentDeviceLanguageIsReused() {
        assertEquals(
            "en-GB",
            chooseConfirmedAndroidVoiceSearchLanguage("en-GB", "en-IE"),
        )
        assertEquals(
            null,
            chooseConfirmedAndroidVoiceSearchLanguage("fr-FR", "en-IE"),
        )
        assertEquals(
            null,
            chooseConfirmedAndroidVoiceSearchLanguage(null, "en-IE"),
        )
    }

    @Test
    fun cachedLocaleAttemptRemainsRetryableAfterRecognizerBecomesReady() {
        assertEquals(
            true,
            shouldRetryAndroidVoiceSearchWithFreshSupport(
                error = SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                cachedAttemptSessionId = 42L,
                sessionId = 42L,
            ),
        )
        assertEquals(
            false,
            shouldRetryAndroidVoiceSearchWithFreshSupport(
                error = SpeechRecognizer.ERROR_NO_MATCH,
                cachedAttemptSessionId = 42L,
                sessionId = 42L,
            ),
        )
        assertEquals(
            false,
            shouldRetryAndroidVoiceSearchWithFreshSupport(
                error = SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                cachedAttemptSessionId = null,
                sessionId = 42L,
            ),
        )
        assertEquals(
            false,
            shouldRetryAndroidVoiceSearchWithFreshSupport(
                error = SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                cachedAttemptSessionId = 41L,
                sessionId = 42L,
            ),
        )
    }

    @Test
    fun languageUnavailableErrorsInvalidateConfirmedLocaleButOtherErrorsDoNot() {
        assertEquals(
            true,
            isAndroidVoiceSearchLanguageUnavailable(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED),
        )
        assertEquals(
            true,
            isAndroidVoiceSearchLanguageUnavailable(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE),
        )
        assertEquals(
            false,
            isAndroidVoiceSearchLanguageUnavailable(SpeechRecognizer.ERROR_NO_MATCH),
        )
        assertEquals(
            false,
            isAndroidVoiceSearchLanguageUnavailable(SpeechRecognizer.ERROR_SERVER),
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
    fun rejectsInvalidRecognizerConfidenceRatherThanRankingItFirst() {
        assertEquals(
            listOf("The Office", "The Matrix"),
            rankVoiceSearchTranscriptAlternatives(
                listOf(
                    VoiceSearchTranscriptAlternative("The Matrix", 1.5f),
                    VoiceSearchTranscriptAlternative("The Office", 0.87f),
                ),
            ),
        )
    }


}
