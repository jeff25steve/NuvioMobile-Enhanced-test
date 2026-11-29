package com.nuvio.app.features.voice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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

internal actual object PlatformVoiceSearch {
    private const val REQUEST_RECORD_AUDIO = 4_631

    private var activityReference: WeakReference<Activity>? = null
    private var recognizer: SpeechRecognizer? = null
    private var waitingForPermission = false
    private var generation = 0

    fun bindActivity(activity: Activity) {
        activityReference = WeakReference(activity)
    }

    fun unbindActivity(activity: Activity) {
        if (activityReference?.get() !== activity) return
        stop()
        activityReference = null
    }

    actual fun start() {
        val activity = activityReference?.get()
        if (activity == null) {
            VoiceSearchCoordinator.receivePlatformError("Voice search isn't available right now. Try again.")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            VoiceSearchCoordinator.receivePlatformError(
                "This Android version doesn't provide secure offline speech recognition. Use Search instead.",
            )
            return
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            waitingForPermission = true
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_RECORD_AUDIO,
            )
            return
        }
        startOnDeviceRecognition(activity)
    }

    actual fun stop() {
        generation += 1
        waitingForPermission = false
        val current = recognizer
        recognizer = null
        runCatching { current?.cancel() }
        runCatching { current?.destroy() }
        VoiceSearchCoordinator.receivePlatformEnded()
    }

    fun handlePermissionResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQUEST_RECORD_AUDIO || !waitingForPermission) return false
        waitingForPermission = false
        val activity = activityReference?.get() ?: return true
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startOnDeviceRecognition(activity)
        } else {
            VoiceSearchCoordinator.receivePlatformError(
                "Microphone access is off. Allow it in app permissions to use Voice search.",
            )
        }
        return true
    }

    private fun startOnDeviceRecognition(activity: Activity) {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity.applicationContext)) {
            VoiceSearchCoordinator.receivePlatformError(
                "This device doesn't have an on-device speech recogniser available. Use Search instead.",
            )
            return
        }

        stopCurrentRecognizer()
        val session = ++generation
        val created = runCatching {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(activity.applicationContext)
        }.getOrElse {
            VoiceSearchCoordinator.receivePlatformError(
                "Offline speech recognition couldn't start on this device. No online fallback was used.",
            )
            return
        }
        recognizer = created
        created.setRecognitionListener(listenerFor(created, session))
        val intent = recognitionIntent(Locale.getDefault().toLanguageTag())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                created.checkRecognitionSupport(
                    intent,
                    activity.mainExecutor,
                    supportCallback(created, activity, session, intent),
                )
            }.onFailure {
                reportUnavailable(session)
            }
        } else {
            startListening(created, intent, session)
        }
    }

    private fun supportCallback(
        target: SpeechRecognizer,
        activity: Activity,
        session: Int,
        request: Intent,
    ): RecognitionSupportCallback = object : RecognitionSupportCallback() {
        override fun onSupportResult(recognitionSupport: RecognitionSupport) {
            if (!isCurrent(target, session)) return
            val requestedTag = request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)
                ?: Locale.getDefault().toLanguageTag()
            val installed = chooseMatchingLanguage(
                recognitionSupport.installedOnDeviceLanguages,
                requestedTag,
            )
            if (installed != null) {
                startListening(target, recognitionIntent(installed), session)
                return
            }

            val downloadable = chooseMatchingLanguage(
                recognitionSupport.supportedOnDeviceLanguages,
                requestedTag,
            )
            if (downloadable != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                requestLanguagePack(target, activity, session, recognitionIntent(downloadable))
            } else {
                VoiceSearchCoordinator.receivePlatformError(
                    "The offline speech language pack isn't installed. Install it in your device's language settings.",
                )
                stopCurrentRecognizer()
            }
        }

        override fun onError(error: Int) {
            reportUnavailable(session)
        }
    }

    private fun requestLanguagePack(
        target: SpeechRecognizer,
        activity: Activity,
        session: Int,
        request: Intent,
    ) {
        runCatching {
            target.triggerModelDownload(
                request,
                activity.mainExecutor,
                object : ModelDownloadListener {
                    override fun onProgress(completedPercent: Int) = Unit

                    override fun onSuccess() {
                        if (isCurrent(target, session)) {
                            startListening(target, request, session)
                        }
                    }

                    override fun onScheduled() {
                        if (isCurrent(target, session)) {
                            VoiceSearchCoordinator.receivePlatformError(
                                "Your device is preparing its offline speech language pack. Try again when it's ready.",
                            )
                            stopCurrentRecognizer()
                        }
                    }

                    override fun onError(error: Int) {
                        if (isCurrent(target, session)) {
                            VoiceSearchCoordinator.receivePlatformError(
                                "The offline speech language pack couldn't be installed. Use Search instead.",
                            )
                            stopCurrentRecognizer()
                        }
                    }
                },
            )
        }.onFailure {
            if (isCurrent(target, session)) {
                VoiceSearchCoordinator.receivePlatformError(
                    "The offline speech language pack couldn't be installed. Use Search instead.",
                )
                stopCurrentRecognizer()
            }
        }
    }

    private fun chooseMatchingLanguage(
        languages: List<String>,
        requestedTag: String,
    ): String? {
        val exact = languages.firstOrNull { it.equals(requestedTag, ignoreCase = true) }
        if (exact != null) return exact
        val requestedLanguage = Locale.forLanguageTag(requestedTag).language
        if (requestedLanguage.isBlank()) return null
        return languages.firstOrNull {
            Locale.forLanguageTag(it).language.equals(requestedLanguage, ignoreCase = true)
        }
    }

    private fun recognitionIntent(languageTag: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // The recognizer itself is created with createOnDeviceSpeechRecognizer(). This extra is
        // additional intent guidance, never a substitute for the on-device recognizer.
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

    private fun startListening(target: SpeechRecognizer, request: Intent, session: Int) {
        if (!isCurrent(target, session)) return
        runCatching { target.startListening(request) }
            .onFailure { reportUnavailable(session) }
    }

    private fun listenerFor(target: SpeechRecognizer, session: Int): RecognitionListener =
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                if (isCurrent(target, session)) {
                    VoiceSearchCoordinator.receivePlatformLevel(((rmsdB - 1f) / 9f).coerceIn(0f, 1f))
                }
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) {
                if (!isCurrent(target, session)) return
                val message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No title was heard. Press and hold Search to try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Microphone access is off. Allow it in app permissions to use Voice search."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        "Offline speech recognition is busy. Try again in a moment."
                    else -> "Offline speech recognition is unavailable. No online fallback was used."
                }
                VoiceSearchCoordinator.receivePlatformError(message)
                stopCurrentRecognizer()
            }
            override fun onResults(results: Bundle?) {
                if (!isCurrent(target, session)) return
                val transcript = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                stopCurrentRecognizer()
                VoiceSearchCoordinator.receivePlatformTranscript(transcript)
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

    private fun isCurrent(target: SpeechRecognizer, session: Int): Boolean =
        generation == session && recognizer === target

    private fun reportUnavailable(session: Int) {
        if (generation != session) return
        VoiceSearchCoordinator.receivePlatformError(
            "Offline speech recognition is unavailable for this language. No online fallback was used.",
        )
        stopCurrentRecognizer()
    }

    private fun stopCurrentRecognizer() {
        val current = recognizer
        recognizer = null
        activeIntent = null
        runCatching { current?.cancel() }
        runCatching { current?.destroy() }
    }
}
