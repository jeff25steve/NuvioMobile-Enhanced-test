package com.nuvio.app.features.voice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.sqrt
import com.nuvio.app.core.ui.normalizeVoiceSearchPcmRms
import com.nuvio.app.core.ui.normalizeVoiceSearchRecognizerRms

/**
 * Map framework failures consistently across recognition and language-support callbacks.
 * Android can report language and request-throttling errors from either callback; collapsing
 * every support error into a generic device failure hides the actionable state from the user.
 */
internal fun mapAndroidVoiceSearchError(error: Int): VoiceSearchPlatformError = when (error) {
    SpeechRecognizer.ERROR_NO_MATCH,
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceSearchPlatformError.NoSpeech
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceSearchPlatformError.PermissionDenied
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> VoiceSearchPlatformError.RecognizerBusy
    SpeechRecognizer.ERROR_CLIENT,
    SpeechRecognizer.ERROR_AUDIO -> VoiceSearchPlatformError.Interrupted
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
    SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> VoiceSearchPlatformError.LanguageUnavailable
    SpeechRecognizer.ERROR_NETWORK,
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
    SpeechRecognizer.ERROR_SERVER,
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
    SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> VoiceSearchPlatformError.OnDeviceUnavailable
    else -> VoiceSearchPlatformError.Unknown
}

/**
 * A recognition service may implement recognition but not the optional API 33 support query.
 * This error is not evidence that on-device recognition itself is unavailable.
 */
internal fun shouldFallbackToRequestOnlyAndroidModelDownload(error: Int): Boolean =
    error == SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS

internal fun shouldFallbackToAndroidRecognitionWithoutSupportCheck(error: Int): Boolean =
    error == SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT

/** Reuse only a locale that has reached onReadyForSpeech in an earlier session. */
internal fun chooseConfirmedAndroidVoiceSearchLanguage(
    confirmedTag: String?,
    requestedTag: String,
): String? {
    if (confirmedTag.isNullOrBlank()) return null
    return chooseMatchingAndroidVoiceSearchLanguage(listOf(confirmedTag), requestedTag)
}

/** A cached locale must be rediscovered when the service says it is no longer usable. */
internal fun isAndroidVoiceSearchLanguageUnavailable(error: Int): Boolean =
    error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE

/**
 * A cached language remains an attempted locale until the recognizer session terminates.
 * onReadyForSpeech confirms startup, not that later callbacks cannot reject that locale.
 */
internal fun shouldRetryAndroidVoiceSearchWithFreshSupport(
    error: Int,
    cachedAttemptSessionId: Long?,
    sessionId: Long,
): Boolean =
    isAndroidVoiceSearchLanguageUnavailable(error) &&
        cachedAttemptSessionId == sessionId

/**
 * Prefer an exact locale, then a neutral language model, then a single unambiguous regional
 * model. Never let service-provided list ordering silently choose between multiple regions.
 */
internal fun chooseMatchingAndroidVoiceSearchLanguage(
    languages: List<String>,
    requestedTag: String,
): String? {
    val requested = Locale.forLanguageTag(requestedTag)
    val requestedLanguage = requested.language
    if (requestedLanguage.isBlank() || requestedLanguage == "und") return null

    val parsed = languages.mapNotNull { tag ->
        val locale = Locale.forLanguageTag(tag)
        if (locale.language.isBlank() || locale.language == "und") null else tag to locale
    }
    val exact = parsed.firstOrNull { (_, locale) ->
        locale.toLanguageTag().equals(requested.toLanguageTag(), ignoreCase = true)
    }
    if (exact != null) return exact.first

    val sameLanguage = parsed.filter { (_, locale) ->
        locale.language.equals(requestedLanguage, ignoreCase = true) &&
            (requested.script.isBlank() || locale.script.isBlank() ||
                locale.script.equals(requested.script, ignoreCase = true))
    }
    val neutral = sameLanguage.filter { (_, locale) -> locale.country.isBlank() }
    if (neutral.size == 1) return neutral.single().first

    // Regional English models differ. For Irish English, British English is the closest
    // available fallback; don't reject the language only because en-IE isn't installed.
    val preferredRegions = when {
        requestedLanguage.equals("en", ignoreCase = true) &&
            requested.country.equals("IE", ignoreCase = true) -> listOf("GB", "US", "AU", "NZ")
        requestedLanguage.equals("en", ignoreCase = true) &&
            requested.country.equals("NZ", ignoreCase = true) -> listOf("NZ", "AU", "GB", "US")
        requestedLanguage.equals("en", ignoreCase = true) &&
            requested.country.equals("AU", ignoreCase = true) -> listOf("AU", "GB", "US")
        else -> emptyList()
    }
    preferredRegions.firstNotNullOfOrNull { region ->
        sameLanguage.firstOrNull { (_, locale) ->
            locale.country.equals(region, ignoreCase = true)
        }?.first
    }?.let { return it }

    if (sameLanguage.size == 1) return sameLanguage.single().first
    return null
}

internal fun mapAndroidVoiceSearchStartFailure(error: Throwable): VoiceSearchPlatformError =
    if (error is SecurityException) {
        VoiceSearchPlatformError.PermissionDenied
    } else {
        VoiceSearchPlatformError.OnDeviceUnavailable
    }

internal enum class AndroidVoiceSearchModelDownloadApi {
    Unavailable,
    RequestOnly,
    WithProgressCallbacks,
}

internal fun androidVoiceSearchModelDownloadApi(sdkInt: Int): AndroidVoiceSearchModelDownloadApi = when {
    sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
        AndroidVoiceSearchModelDownloadApi.WithProgressCallbacks
    sdkInt >= Build.VERSION_CODES.TIRAMISU ->
        AndroidVoiceSearchModelDownloadApi.RequestOnly
    else -> AndroidVoiceSearchModelDownloadApi.Unavailable
}

internal sealed interface AndroidVoiceSearchLanguageAvailability {
    data class Installed(val tag: String) : AndroidVoiceSearchLanguageAvailability
    data class PendingDownload(val tag: String) : AndroidVoiceSearchLanguageAvailability
    data class Downloadable(val tag: String) : AndroidVoiceSearchLanguageAvailability
    data object Unsupported : AndroidVoiceSearchLanguageAvailability
}

/** Resolve installed and already-pending models before considering a new download request. */
internal fun resolveAndroidVoiceSearchLanguageAvailability(
    installedLanguages: List<String>,
    pendingLanguages: List<String>,
    downloadableLanguages: List<String>,
    requestedTag: String,
): AndroidVoiceSearchLanguageAvailability {
    chooseMatchingAndroidVoiceSearchLanguage(installedLanguages, requestedTag)?.let {
        return AndroidVoiceSearchLanguageAvailability.Installed(it)
    }
    chooseMatchingAndroidVoiceSearchLanguage(pendingLanguages, requestedTag)?.let {
        return AndroidVoiceSearchLanguageAvailability.PendingDownload(it)
    }
    chooseMatchingAndroidVoiceSearchLanguage(downloadableLanguages, requestedTag)?.let {
        return AndroidVoiceSearchLanguageAvailability.Downloadable(it)
    }
    return AndroidVoiceSearchLanguageAvailability.Unsupported
}


/** Sanitize catalogue titles before putting them in Android's contextual ASR hint extra. */
internal fun sanitizeAndroidVoiceSearchBiasingPhrases(phrases: List<String>): List<String> =
    phrases.asSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && it.length <= 80 }
        .distinctBy { LocalTitleMatcher.normalize(it) }
        .take(100)
        .toList()

internal fun mapAndroidVoiceSearchAlternatives(
    transcripts: List<String>,
    confidenceScores: FloatArray?,
): List<VoiceSearchTranscriptAlternative> = transcripts.mapIndexed { index, transcript ->
    VoiceSearchTranscriptAlternative(
        text = transcript,
        confidence = confidenceScores?.getOrNull(index),
    )
}

internal fun shouldApplyAndroidVoiceSearchBiasingPhrases(apiLevel: Int, phrases: List<String>): Boolean =
    apiLevel >= 33 && sanitizeAndroidVoiceSearchBiasingPhrases(phrases).isNotEmpty()

/** Only a result for the currently requested recognition may bypass a missing ready event. */
internal fun androidVoiceSearchFinalResultIsCurrent(
    currentRecognizerSession: Boolean,
    pendingRecognitionSessionId: Long?,
    sessionId: Long,
): Boolean = currentRecognizerSession && pendingRecognitionSessionId == sessionId

private data class AndroidVoiceSearchStartupTiming(
    val sessionId: Long,
    val startedAtMs: Long,
    var permissionResolvedAtMs: Long? = null,
    var supportCheckStartedAtMs: Long? = null,
    var supportCheckCompletedAtMs: Long? = null,
    var modelDownloadStartedAtMs: Long? = null,
    var modelDownloadScheduledAtMs: Long? = null,
    var modelDownloadCompletedAtMs: Long? = null,
    var recognizerStartRequestedAtMs: Long? = null,
    var recognizerReadyAtMs: Long? = null,
    var firstUsefulHypothesisAtMs: Long? = null,
    var finalResultAtMs: Long? = null,
)

actual object PlatformVoiceSearch {
    private const val REQUEST_RECORD_AUDIO = 4_631
    private const val SUPPORT_CHECK_TIMEOUT_MS = 2_000L
    private const val LISTENING_START_TIMEOUT_MS = 15_000L
    private const val FINAL_RESULT_TIMEOUT_MS = 12_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val modelDownloadGate = AndroidVoiceSearchModelDownloadGate(
        scheduleTimeout = { task, delay -> mainHandler.postDelayed(task, delay) },
        removeTimeout = mainHandler::removeCallbacks,
    )
    private var activityReference: WeakReference<Activity>? = null
    private var recognizer: SpeechRecognizer? = null
    private var waitingForPermissionSession: Long? = null
    private var activeSessionId: Long? = null
    private var contextualPhrases: List<String> = emptyList()
    private var generation = 0L
    private var pendingSupportCheckTarget: SpeechRecognizer? = null
    private var pendingSupportCheckSessionId: Long? = null
    private var supportCheckTimeout: Runnable? = null
    private var listeningStartTimeout: Runnable? = null
    private var finalResultTimeout: Runnable? = null
    private var startupTiming: AndroidVoiceSearchStartupTiming? = null
    // This cache is session-safe and process-local: keep only a locale that actually reached
    // onReadyForSpeech, and never persist recognizer availability across app launches.
    private var confirmedInstalledLanguageTag: String? = null
    private var pendingRecognitionLanguageTag: String? = null
    private var pendingRecognitionSessionId: Long? = null
    private var cachedLanguageAttemptSessionId: Long? = null

    private fun finishStartupTiming(sessionId: Long, outcome: String) {
        val timing = startupTiming?.takeIf { it.sessionId == sessionId } ?: return
        fun elapsedSince(start: Long, end: Long?): Long? = end?.let { (it - start).coerceAtLeast(0L) }
        val started = timing.startedAtMs
        Log.i(
            "NuvioVoiceSearch",
            "startup outcome=$outcome " +
                "permissionMs=${elapsedSince(started, timing.permissionResolvedAtMs)} " +
                "supportCheckMs=${timing.supportCheckStartedAtMs?.let { elapsedSince(it, timing.supportCheckCompletedAtMs) }} " +
                "modelPreparationMs=${elapsedSince(timing.modelDownloadStartedAtMs ?: started, timing.modelDownloadCompletedAtMs)} " +
                "modelDownloadScheduledMs=${elapsedSince(started, timing.modelDownloadScheduledAtMs)} " +
                "recognizerCommandMs=${elapsedSince(started, timing.recognizerStartRequestedAtMs)} " +
                "recognizerStartupMs=${elapsedSince(timing.recognizerStartRequestedAtMs ?: started, timing.recognizerReadyAtMs)} " +
                "readyForSpeechMs=${elapsedSince(started, timing.recognizerReadyAtMs)} " +
                "firstUsefulHypothesisMs=${elapsedSince(started, timing.firstUsefulHypothesisAtMs)} " +
                "firstUsefulAfterReadyMs=${elapsedSince(timing.recognizerReadyAtMs ?: started, timing.firstUsefulHypothesisAtMs)} " +
                "finalResultMs=${elapsedSince(started, timing.finalResultAtMs)}",
        )
        startupTiming = null
    }

    fun bindActivity(activity: Activity) {
        runOnMain { activityReference = WeakReference(activity) }
    }

    fun shouldCancelOnActivityStop(): Boolean = waitingForPermissionSession == null

    fun unbindActivity(activity: Activity) {
        runOnMain {
            if (activityReference?.get() !== activity) return@runOnMain
            activeSessionId?.let(::stopOnMain)
            activityReference = null
        }
    }

    actual fun start(sessionId: Long, contextualPhrases: List<String>) {
        val safePhrases = sanitizeAndroidVoiceSearchBiasingPhrases(contextualPhrases)
        runOnMain { startOnMain(sessionId, safePhrases) }
    }

    private fun startOnMain(sessionId: Long, contextualPhrases: List<String>) {
        if (!VoiceSearchCoordinator.allowCurrentSessionWork(sessionId)) return
        startupTiming = AndroidVoiceSearchStartupTiming(sessionId, SystemClock.elapsedRealtime())
        this.contextualPhrases = contextualPhrases
        activeSessionId = sessionId
        generation = sessionId
        val activity = activityReference?.get()
        if (activity == null) {
            VoiceSearchCoordinator.receivePlatformError(sessionId, VoiceSearchPlatformError.OnDeviceUnavailable)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            VoiceSearchCoordinator.receivePlatformError(sessionId, VoiceSearchPlatformError.OnDeviceUnavailable)
            return
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            waitingForPermissionSession = sessionId
            VoiceSearchCoordinator.receivePlatformPreparing(sessionId)
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_RECORD_AUDIO,
            )
            return
        }
        startOnDeviceRecognition(activity, sessionId)
    }

    actual fun stop(sessionId: Long) {
        runOnMain { stopOnMain(sessionId) }
    }

    private fun stopOnMain(sessionId: Long) {
        if (activeSessionId != sessionId) return
        finishStartupTiming(sessionId, "cancelled")
        generation += 1L
        activeSessionId = null
        waitingForPermissionSession = null
        contextualPhrases = emptyList()
        stopCurrentRecognizer()
        VoiceSearchCoordinator.receivePlatformEnded(sessionId)
    }

    actual fun setVoiceSurfaceVisible(sessionId: Long, visible: Boolean) = Unit

    // Android renders voice feedback in the Compose navigation surface. The native-tab
    // notification bridge is iOS-only, so this platform hook intentionally has no side effect.
    actual fun showFeedback(message: String) = Unit

    fun handlePermissionResult(requestCode: Int, grantResults: IntArray): Boolean {
        val sessionId = waitingForPermissionSession ?: return false
        if (requestCode != REQUEST_RECORD_AUDIO || activeSessionId != sessionId) return false
        if (!VoiceSearchCoordinator.allowCurrentSessionWork(sessionId)) {
            stopOnMain(sessionId)
            return true
        }
        waitingForPermissionSession = null
        val activity = activityReference?.get()
        if (activity == null) {
            finishStartupTiming(sessionId, "activity-unavailable")
            activeSessionId = null
            generation += 1L
            contextualPhrases = emptyList()
            VoiceSearchCoordinator.receivePlatformError(sessionId, VoiceSearchPlatformError.Interrupted)
            return true
        }
        startupTiming?.takeIf { it.sessionId == sessionId }?.permissionResolvedAtMs =
            SystemClock.elapsedRealtime()
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startOnDeviceRecognition(activity, sessionId)
        } else {
            finishStartupTiming(sessionId, "permission-denied")
            activeSessionId = null
            generation += 1L
            contextualPhrases = emptyList()
            VoiceSearchCoordinator.receivePlatformError(sessionId, VoiceSearchPlatformError.PermissionDenied)
        }
        return true
    }

    private fun startOnDeviceRecognition(
        activity: Activity,
        sessionId: Long,
        forceSupportCheck: Boolean = false,
    ) {
        if (activeSessionId != sessionId || !VoiceSearchCoordinator.allowCurrentSessionWork(sessionId)) return
        VoiceSearchCoordinator.receivePlatformPreparing(sessionId)
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity.applicationContext)) {
            VoiceSearchCoordinator.receivePlatformError(sessionId, VoiceSearchPlatformError.OnDeviceUnavailable)
            return
        }

        stopCurrentRecognizer()
        val created = try {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(activity.applicationContext)
        } catch (error: Exception) {
            VoiceSearchCoordinator.receivePlatformError(
                sessionId,
                mapAndroidVoiceSearchStartFailure(error),
            )
            return
        }
        recognizer = created
        created.setRecognitionListener(listenerFor(created, sessionId))
        val requestedLocale = Locale.forLanguageTag(Locale.getDefault().toLanguageTag())
        val requestedTag = requestedLocale.toLanguageTag()
        val requestedIntent = recognitionIntent(requestedTag)
        val confirmedLocale = if (forceSupportCheck) {
            null
        } else {
            chooseConfirmedAndroidVoiceSearchLanguage(
                confirmedInstalledLanguageTag,
                requestedTag,
            )
        }
        if (confirmedLocale != null) {
            cachedLanguageAttemptSessionId = sessionId
            startListening(created, recognitionIntent(confirmedLocale), sessionId)
            return
        }
        cachedLanguageAttemptSessionId = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            beginRecognitionSupportCheck(created, activity, sessionId, requestedIntent)
        } else {
            startListening(created, requestedIntent, sessionId)
        }
    }

    private fun beginRecognitionSupportCheck(
        target: SpeechRecognizer,
        activity: Activity,
        sessionId: Long,
        request: Intent,
    ) {
        if (!isCurrentForPlatformWork(target, sessionId)) return
        startupTiming?.takeIf { it.sessionId == sessionId }?.supportCheckStartedAtMs = SystemClock.elapsedRealtime()
        clearSupportCheckTimeout()
        pendingSupportCheckTarget = target
        pendingSupportCheckSessionId = sessionId
        val timeout = Runnable {
            if (consumePendingSupportCheck(target, sessionId)) {
                startupTiming?.takeIf { it.sessionId == sessionId }?.supportCheckCompletedAtMs = SystemClock.elapsedRealtime()
                // A delayed or silent support query must not block on-device recognition.
                startListening(target, request, sessionId)
            }
        }
        supportCheckTimeout = timeout
        mainHandler.postDelayed(timeout, SUPPORT_CHECK_TIMEOUT_MS)

        try {
            if (!isCurrentForPlatformWork(target, sessionId)) return
            target.checkRecognitionSupport(
                request,
                activity.mainExecutor,
                supportCallback(target, activity, sessionId, request),
            )
        } catch (_: Exception) {
            if (consumePendingSupportCheck(target, sessionId)) {
                startListening(target, request, sessionId)
            }
        }
    }

    private fun consumePendingSupportCheck(
        target: SpeechRecognizer,
        sessionId: Long,
    ): Boolean {
        if (pendingSupportCheckTarget !== target || pendingSupportCheckSessionId != sessionId) {
            return false
        }
        pendingSupportCheckTarget = null
        pendingSupportCheckSessionId = null
        clearSupportCheckTimeout()
        return true
    }

    private fun clearSupportCheckTimeout() {
        supportCheckTimeout?.let(mainHandler::removeCallbacks)
        supportCheckTimeout = null
    }

    private fun clearListeningStartTimeout() {
        listeningStartTimeout?.let(mainHandler::removeCallbacks)
        listeningStartTimeout = null
    }

    private fun supportCallback(
        target: SpeechRecognizer,
        activity: Activity,
        sessionId: Long,
        request: Intent,
    ): RecognitionSupportCallback = object : RecognitionSupportCallback {
        override fun onSupportResult(recognitionSupport: RecognitionSupport) {
            if (!isCurrentForPlatformWork(target, sessionId) || !consumePendingSupportCheck(target, sessionId)) return
            startupTiming?.takeIf { it.sessionId == sessionId }?.supportCheckCompletedAtMs = SystemClock.elapsedRealtime()
            val requestedTag = request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)
                ?: Locale.getDefault().toLanguageTag()
            val installedMatch = chooseMatchingAndroidVoiceSearchLanguage(
                recognitionSupport.installedOnDeviceLanguages,
                requestedTag,
            )
            val downloadableMatch = chooseMatchingAndroidVoiceSearchLanguage(
                recognitionSupport.supportedOnDeviceLanguages,
                requestedTag,
            )
            val pendingMatch = chooseMatchingAndroidVoiceSearchLanguage(
                recognitionSupport.pendingOnDeviceLanguages,
                requestedTag,
            )
            // Prefer the installed locale closest to the device language. For Irish English,
            // en-GB is the first documented practical fallback, then neutral/regional options.
            when {
                installedMatch != null -> {
                    startListening(target, recognitionIntent(installedMatch), sessionId)
                }
                pendingMatch != null -> {
                    finishStartupTiming(sessionId, "language-download-scheduled")
                    VoiceSearchCoordinator.receivePlatformError(
                        sessionId,
                        VoiceSearchPlatformError.LanguageDownloadScheduled,
                    )
                    stopCurrentRecognizer()
                }
                downloadableMatch != null -> {
                    val languageIntent = recognitionIntent(downloadableMatch)
                    when (androidVoiceSearchModelDownloadApi(Build.VERSION.SDK_INT)) {
                        AndroidVoiceSearchModelDownloadApi.WithProgressCallbacks ->
                            requestLanguagePack(target, activity, sessionId, languageIntent)
                        AndroidVoiceSearchModelDownloadApi.RequestOnly ->
                            requestLanguagePackWithoutProgress(target, sessionId, languageIntent)
                        AndroidVoiceSearchModelDownloadApi.Unavailable -> {
                            VoiceSearchCoordinator.receivePlatformError(
                                sessionId,
                                VoiceSearchPlatformError.LanguageUnavailable,
                            )
                            stopCurrentRecognizer()
                        }
                    }
                }
                else -> {
                    finishStartupTiming(sessionId, "language-download-failed")
                    VoiceSearchCoordinator.receivePlatformError(
                        sessionId,
                        VoiceSearchPlatformError.LanguageUnavailable,
                    )
                    stopCurrentRecognizer()
                }
            }
        }

        override fun onError(error: Int) {
            if (!isCurrentForPlatformWork(target, sessionId) || !consumePendingSupportCheck(target, sessionId)) return
            startupTiming?.takeIf { it.sessionId == sessionId }?.supportCheckCompletedAtMs = SystemClock.elapsedRealtime()
            if (shouldFallbackToAndroidRecognitionWithoutSupportCheck(error)) {
                // The support query is optional; try the requested on-device recognition anyway.
                startListening(target, request, sessionId)
                return
            }
            VoiceSearchCoordinator.receivePlatformError(
                sessionId,
                mapAndroidVoiceSearchError(error),
            )
            stopCurrentRecognizer()
        }
    }

    /**
     * Android 13 exposes the request-only overload. It has no completion callback, so let the
     * system own the download and ask the user to retry after the model becomes available.
     */
    private fun requestLanguagePackWithoutProgress(
        target: SpeechRecognizer,
        sessionId: Long,
        request: Intent,
    ) {
        if (!isCurrentForPlatformWork(target, sessionId)) return
        startupTiming?.takeIf { it.sessionId == sessionId }?.modelDownloadStartedAtMs =
            SystemClock.elapsedRealtime()
        try {
            if (!isCurrentForPlatformWork(target, sessionId)) return
            target.triggerModelDownload(request)
            if (isCurrentForPlatformWork(target, sessionId)) {
                startupTiming?.takeIf { it.sessionId == sessionId }?.modelDownloadScheduledAtMs =
                    SystemClock.elapsedRealtime()
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    VoiceSearchPlatformError.LanguageDownloadScheduled,
                )
                stopCurrentRecognizer()
            }
        } catch (_: Exception) {
            if (isCurrentForPlatformWork(target, sessionId)) {
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    VoiceSearchPlatformError.LanguageUnavailable,
                )
                stopCurrentRecognizer()
            }
        }
    }

    private fun requestLanguagePack(
        target: SpeechRecognizer,
        activity: Activity,
        sessionId: Long,
        request: Intent,
    ) {
        if (!isCurrentForPlatformWork(target, sessionId)) return
        startupTiming?.takeIf { it.sessionId == sessionId }?.modelDownloadStartedAtMs =
            SystemClock.elapsedRealtime()
        val attempt = modelDownloadGate.begin(target, sessionId) {
            if (isCurrentForPlatformWork(target, sessionId)) {
                finishStartupTiming(sessionId, "model-preparation-timeout")
                // End only this app interaction. The service may still download
                // the offline model; no automatic retry or listening is started.
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    VoiceSearchPlatformError.Interrupted,
                )
                stopCurrentRecognizer(cancelListening = false)
            }
        }
        fun consumeCurrentAttempt(): Boolean =
            isCurrentForPlatformWork(target, sessionId) &&
                modelDownloadGate.consume(attempt, target, sessionId)

        try {
            if (!isCurrentForPlatformWork(target, sessionId)) return
            target.triggerModelDownload(
                request,
                activity.mainExecutor,
                object : ModelDownloadListener {
                    override fun onProgress(completedPercent: Int) = Unit

                    override fun onSuccess() {
                        if (consumeCurrentAttempt()) {
                            startupTiming?.takeIf { it.sessionId == sessionId }?.modelDownloadCompletedAtMs =
                                SystemClock.elapsedRealtime()
                            startListening(target, request, sessionId)
                        }
                    }

                    override fun onScheduled() {
                        if (consumeCurrentAttempt()) {
                            startupTiming?.takeIf { it.sessionId == sessionId }?.modelDownloadScheduledAtMs =
                                SystemClock.elapsedRealtime()
                            finishStartupTiming(sessionId, "language-download-scheduled")
                            VoiceSearchCoordinator.receivePlatformError(
                                sessionId,
                                VoiceSearchPlatformError.LanguageDownloadScheduled,
                            )
                            stopCurrentRecognizer()
                        }
                    }

                    override fun onError(error: Int) {
                        if (!consumeCurrentAttempt()) return
                        if (shouldFallbackToRequestOnlyAndroidModelDownload(error)) {
                            // Some services accept model requests but cannot stream download events.
                            requestLanguagePackWithoutProgress(target, sessionId, request)
                            return
                        }
                        VoiceSearchCoordinator.receivePlatformError(
                            sessionId,
                            mapAndroidVoiceSearchError(error),
                        )
                        stopCurrentRecognizer()
                    }
                },
            )
        } catch (_: Exception) {
            if (consumeCurrentAttempt()) {
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    VoiceSearchPlatformError.LanguageUnavailable,
                )
                stopCurrentRecognizer()
            }
        }
    }

    private fun recognitionIntent(languageTag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            // Voice Search is a short title query, not dictation. Android documents this
            // model as tuned for search terms; the recognizer itself remains on-device.
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // The recognizer itself is created with createOnDeviceSpeechRecognizer().
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // Don't request language auto-detection for a single-locale title utterance.
            // The locale is selected from installed on-device models before listening begins.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_REQUEST_WORD_CONFIDENCE, true)
            }
            if (shouldApplyAndroidVoiceSearchBiasingPhrases(Build.VERSION.SDK_INT, contextualPhrases)) {
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_BIASING_STRINGS,
                    ArrayList(sanitizeAndroidVoiceSearchBiasingPhrases(contextualPhrases)),
                )
            }
        }

    private fun startListening(target: SpeechRecognizer, request: Intent, sessionId: Long) {
        if (!isCurrentForPlatformWork(target, sessionId)) return
        pendingRecognitionLanguageTag = request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)
        startupTiming?.takeIf { it.sessionId == sessionId }?.recognizerStartRequestedAtMs =
            SystemClock.elapsedRealtime()
        clearListeningStartTimeout()
        val timeout = Runnable {
            if (isCurrentForPlatformWork(target, sessionId)) {
                listeningStartTimeout = null
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    VoiceSearchPlatformError.OnDeviceUnavailable,
                )
                stopCurrentRecognizer()
            }
        }
        listeningStartTimeout = timeout
        mainHandler.postDelayed(timeout, LISTENING_START_TIMEOUT_MS)

        try {
            if (!isCurrentForPlatformWork(target, sessionId)) return
            pendingRecognitionSessionId = sessionId
            target.startListening(request)
        } catch (error: Exception) {
            clearListeningStartTimeout()
            if (isCurrentForPlatformWork(target, sessionId)) {
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    mapAndroidVoiceSearchStartFailure(error),
                )
                stopCurrentRecognizer()
            }
        }
    }

    private fun listenerFor(target: SpeechRecognizer, sessionId: Long): RecognitionListener =
        object : RecognitionListener {
            // Prefer the recognizer's transient PCM callback when available. It is not guaranteed,
            // so rmsdB remains a fallback when no recent PCM buffer has arrived.
            private var lastPcmBufferTimeNanos = 0L

            override fun onReadyForSpeech(params: Bundle?) {
                if (isCurrentForPlatformWork(target, sessionId)) {
                    clearListeningStartTimeout()
                    startupTiming?.takeIf { it.sessionId == sessionId }?.recognizerReadyAtMs =
                        SystemClock.elapsedRealtime()
                    if (pendingRecognitionSessionId == sessionId) {
                        pendingRecognitionLanguageTag?.let { confirmedInstalledLanguageTag = it }
                    }
                    // Keep the cached-locale attempt marker until this recognizer terminates.
                    // A service may report LANGUAGE_UNAVAILABLE after onReadyForSpeech.
                    VoiceSearchCoordinator.receivePlatformListening(sessionId)
                }
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                if (!isCurrent(target, sessionId)) return
                val pcmIsFresh = lastPcmBufferTimeNanos != 0L &&
                    android.os.SystemClock.elapsedRealtimeNanos() - lastPcmBufferTimeNanos < 250_000_000L
                if (!pcmIsFresh) {
                    VoiceSearchCoordinator.receivePlatformLevel(
                        sessionId,
                        normalizeVoiceSearchRecognizerRms(rmsdB),
                    )
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {
                if (!isCurrent(target, sessionId)) return
                val level = normalizedPcmBufferLevel(buffer) ?: return
                lastPcmBufferTimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
                VoiceSearchCoordinator.receivePlatformLevel(sessionId, level)
            }
            override fun onEndOfSpeech() {
                if (isCurrentForPlatformWork(target, sessionId)) {
                    // Stop driving the live waveform while the final transcript is being produced.
                    VoiceSearchCoordinator.receivePlatformLevel(sessionId, 0f)
                    scheduleFinalResultTimeout(target, sessionId)
                }
            }

            override fun onError(error: Int) {
                if (!isCurrentForPlatformWork(target, sessionId)) return
                clearListeningStartTimeout()
                clearFinalResultTimeout()
                if (
                    shouldRetryAndroidVoiceSearchWithFreshSupport(
                        error = error,
                        cachedAttemptSessionId = cachedLanguageAttemptSessionId,
                        sessionId = sessionId,
                    )
                ) {
                    // A previously confirmed locale can become unavailable after a recognizer
                    // service update or model change. Retry once with a fresh support response.
                    cachedLanguageAttemptSessionId = null
                    if (confirmedInstalledLanguageTag == pendingRecognitionLanguageTag) {
                        confirmedInstalledLanguageTag = null
                    }
                    pendingRecognitionLanguageTag = null
                    pendingRecognitionSessionId = null
                    val activity = activityReference?.get()
                    stopCurrentRecognizer()
                    if (activity != null && activeSessionId == sessionId) {
                        startOnDeviceRecognition(
                            activity = activity,
                            sessionId = sessionId,
                            forceSupportCheck = true,
                        )
                    } else {
                        VoiceSearchCoordinator.receivePlatformError(
                            sessionId,
                            VoiceSearchPlatformError.OnDeviceUnavailable,
                        )
                    }
                    return
                }
                finishStartupTiming(sessionId, "error:${mapAndroidVoiceSearchError(error)}")
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    mapAndroidVoiceSearchError(error),
                )
                stopCurrentRecognizer()
            }

            override fun onResults(results: Bundle?) {
                // A service can deliver a final result without ever delivering ready.
                // Only the exact started recognizer may complete preparation; a support
                // query/model-download callback has not requested microphone recognition.
                if (!androidVoiceSearchFinalResultIsCurrent(
                        isCurrentForPlatformWork(target, sessionId), pendingRecognitionSessionId, sessionId,
                    )
                ) return
                clearListeningStartTimeout()
                clearFinalResultTimeout()
                val transcriptQuality = VoiceSearchTranscriptQuality(
                    alternatives = mapAndroidVoiceSearchAlternatives(
                        transcripts = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty(),
                        confidenceScores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES),
                    ),
                )
                startupTiming?.takeIf { it.sessionId == sessionId }?.let { timing ->
                    val now = SystemClock.elapsedRealtime()
                    if (timing.firstUsefulHypothesisAtMs == null &&
                        transcriptQuality.alternatives.any { it.text.trim().length >= 2 }
                    ) {
                        timing.firstUsefulHypothesisAtMs = now
                    }
                    timing.finalResultAtMs = now
                }
                finishStartupTiming(sessionId, "completed")
                stopCurrentRecognizer()
                VoiceSearchCoordinator.receivePlatformTranscriptQuality(
                    sessionId, transcriptQuality, startedBeforeReady = true,
                )
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!isCurrentForPlatformWork(target, sessionId)) return
                val transcripts = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                val confidenceScores = partialResults?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                if (transcripts.any { it.isNotBlank() && it.trim().length >= 2 }) {
                    startupTiming?.takeIf {
                        it.sessionId == sessionId && it.firstUsefulHypothesisAtMs == null
                    }?.firstUsefulHypothesisAtMs = SystemClock.elapsedRealtime()
                }
                if (transcripts.any(String::isNotBlank)) {
                    VoiceSearchCoordinator.receivePlatformPartialTranscripts(
                        sessionId,
                        transcripts,
                        confidenceScores?.toList().orEmpty(),
                    )
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }


    /**
     * SpeechRecognizer documents this callback as big-endian signed 16-bit mono PCM when
     * supplied, but does not guarantee that it is delivered. Measure the transient buffer in
     * place; no samples are retained or sent elsewhere.
     */
    private fun normalizedPcmBufferLevel(buffer: ByteArray?): Float? {
        if (buffer == null || buffer.size < 2) return null
        var squareSum = 0.0
        var sampleCount = 0
        var index = 0
        while (index + 1 < buffer.size) {
            val sample = (
                ((buffer[index].toInt() and 0xFF) shl 8) or
                    (buffer[index + 1].toInt() and 0xFF)
                ).toShort()
            val normalized = sample.toFloat() / 32768f
            squareSum += normalized.toDouble() * normalized.toDouble()
            sampleCount++
            index += 2
        }
        if (sampleCount == 0) return null
        val rms = sqrt(squareSum / sampleCount.toDouble()).toFloat()
        return normalizeVoiceSearchPcmRms(rms)
    }

    private fun isCurrent(target: SpeechRecognizer, sessionId: Long): Boolean =
        generation == sessionId && activeSessionId == sessionId && recognizer === target

    private fun isCurrentForPlatformWork(target: SpeechRecognizer, sessionId: Long): Boolean =
        isCurrent(target, sessionId) && VoiceSearchCoordinator.allowCurrentSessionWork(sessionId)

    /** Bound the recognizer's final decoding phase after it reports end-of-speech. */
    private fun scheduleFinalResultTimeout(target: SpeechRecognizer, sessionId: Long) {
        clearFinalResultTimeout()
        val timeout = Runnable {
            if (isCurrentForPlatformWork(target, sessionId)) {
                finalResultTimeout = null
                VoiceSearchCoordinator.receivePlatformError(
                    sessionId,
                    VoiceSearchPlatformError.Interrupted,
                )
                stopCurrentRecognizer()
            }
        }
        finalResultTimeout = timeout
        mainHandler.postDelayed(timeout, FINAL_RESULT_TIMEOUT_MS)
    }

    private fun clearFinalResultTimeout() {
        finalResultTimeout?.let(mainHandler::removeCallbacks)
        finalResultTimeout = null
    }

    private fun stopCurrentRecognizer(cancelListening: Boolean = true) {
        modelDownloadGate.clear()
        clearSupportCheckTimeout()
        clearFinalResultTimeout()
        pendingSupportCheckTarget = null
        pendingSupportCheckSessionId = null
        clearListeningStartTimeout()
        val current = recognizer
        recognizer = null
        pendingRecognitionLanguageTag = null
        pendingRecognitionSessionId = null
        cachedLanguageAttemptSessionId = null
        try {
            if (cancelListening) current?.cancel()
        } catch (_: Exception) {
            // Best-effort stop; a failed cancellation must not skip destroy().
        }
        try {
            current?.destroy()
        } catch (_: Exception) {
            // The session has already been fenced; teardown failures are non-recoverable here.
        }
    }

    private inline fun runOnMain(crossinline action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post { action() }
        }
    }
}
