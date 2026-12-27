package com.nuvio.app.features.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import kotlin.math.roundToInt
import android.os.Handler
import android.os.Looper
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import java.lang.ref.WeakReference

internal object PlayerPictureInPictureManager {
    internal data class SessionState(
        val isActive: Boolean = false,
        val isPlaying: Boolean = false,
        val videoSize: IntSize = IntSize.Zero,
    )

    /** Retained by exactly one ManagePlayerPictureInPicture composition. */
    internal class Session(activity: Activity) {
        val activity = WeakReference(activity)
        var state = SessionState()
        var lastAppliedState: SessionState? = null
        var wasInPip = false
        var pendingExit: Runnable? = null
    }

    /** Retained by exactly one player engine DisposableEffect. */
    internal class PauseRegistration(activity: Activity, val callback: () -> Unit) {
        val activity = WeakReference(activity)
    }

    private val sessions = PictureInPictureActivitySlots<Activity, Session>()
    private val pauseRegistrations = PictureInPictureActivitySlots<Activity, PauseRegistration>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun createSession(activity: Activity): Session = Session(activity)

    fun beginSession(session: Session) {
        val activity = session.activity.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val previous = sessions.replace(activity, session)
        if (previous === session) return
        previous?.let(::clearPendingPictureInPictureExitCheck)
        session.wasInPip = activity.currentPictureInPictureMode()
    }

    fun updateSession(
        session: Session,
        isActive: Boolean,
        isPlaying: Boolean,
        videoSize: IntSize,
    ) {
        val activity = session.activity.get() ?: return
        if (sessions.current(activity) !== session) return
        session.state = SessionState(
            isActive = isActive,
            isPlaying = isPlaying,
            videoSize = videoSize,
        )
        applyPictureInPictureParams(activity, session)
    }

    fun clearSession(session: Session) {
        val activity = session.activity.get() ?: return
        if (!sessions.remove(activity, session)) return
        clearPendingPictureInPictureExitCheck(session)
        session.state = SessionState()
        applyPictureInPictureParams(activity, session)
    }

    fun registerPausePlaybackCallback(activity: Activity, callback: () -> Unit): PauseRegistration? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val registration = PauseRegistration(activity, callback)
        pauseRegistrations.replace(activity, registration)
        // A pending exit belongs to its original engine, not its replacement.
        sessions.current(activity)?.let(::clearPendingPictureInPictureExitCheck)
        return registration
    }

    fun unregisterPausePlaybackCallback(registration: PauseRegistration) {
        val activity = registration.activity.get() ?: return
        if (!pauseRegistrations.remove(activity, registration)) return
        sessions.current(activity)?.let(::clearPendingPictureInPictureExitCheck)
    }

    fun onUserLeaveHint(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return false
        }
        val session = sessions.current(activity) ?: return false
        return enterIfEligible(activity, session.state)
    }

    fun onPictureInPictureModeChanged(
        activity: ComponentActivity,
        isInPictureInPictureMode: Boolean,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val session = sessions.current(activity) ?: return
        val exited = session.wasInPip && !isInPictureInPictureMode
        session.wasInPip = isInPictureInPictureMode
        clearPendingPictureInPictureExitCheck(session)
        if (!exited) return
        val registration = pauseRegistrations.current(activity) ?: return
        val activityRef = WeakReference(activity)
        val exitCheck = Runnable {
            session.pendingExit = null
            val owner = activityRef.get() ?: return@Runnable
            if (sessions.current(owner) !== session || pauseRegistrations.current(owner) !== registration) {
                return@Runnable
            }
            val returnedToForeground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (!returnedToForeground || owner.isFinishing || owner.isDestroyed) {
                registration.callback()
            }
        }
        session.pendingExit = exitCheck
        mainHandler.postDelayed(exitCheck, 250L)
    }

    private fun applyPictureInPictureParams(activity: Activity, session: Session) {
        if (!activity.canUsePictureInPicture()) return
        if (session.lastAppliedState == session.state) return
        if (runCatching { activity.setPictureInPictureParams(buildParams(session.state)) }.isSuccess) {
            session.lastAppliedState = session.state
        }
    }

    private fun enterIfEligible(activity: Activity, state: SessionState): Boolean {
        if (!activity.canUsePictureInPicture()) return false
        if (!state.isActive || !state.isPlaying) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInPictureInPictureMode) return false
        return runCatching { activity.enterPictureInPictureMode(buildParams(state)) }.getOrDefault(false)
    }

    private fun buildParams(state: SessionState): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        buildAspectRatio(state.videoSize)?.let(builder::setAspectRatio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(state.isActive && state.isPlaying)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun buildAspectRatio(videoSize: IntSize): Rational? {
        if (videoSize.width <= 0 || videoSize.height <= 0) return null

        val width = videoSize.width.coerceAtLeast(1)
        val height = videoSize.height.coerceAtLeast(1)
        val ratio = width.toDouble() / height.toDouble()

        return when {
            ratio > MaxPictureInPictureAspectRatio ->
                Rational((MaxPictureInPictureAspectRatio * 100).roundToInt(), 100)
            ratio < MinPictureInPictureAspectRatio ->
                Rational(100, (MaxPictureInPictureAspectRatio * 100).roundToInt())
            else -> Rational(width, height)
        }
    }

    private fun clearPendingPictureInPictureExitCheck(session: Session) {
        session.pendingExit?.let(mainHandler::removeCallbacks)
        session.pendingExit = null
    }

    private fun Activity.currentPictureInPictureMode(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode

    private fun Activity.canUsePictureInPicture(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (isFinishing || isDestroyed) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        if (this is ComponentActivity && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
        return true
    }

    private const val MaxPictureInPictureAspectRatio = 2.39
    private const val MinPictureInPictureAspectRatio = 1.0 / MaxPictureInPictureAspectRatio
}
