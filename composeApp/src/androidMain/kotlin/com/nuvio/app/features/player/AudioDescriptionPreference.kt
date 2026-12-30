@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters

/** Retain Media3 language, renderer capability, and explicit track override precedence. */
internal fun TrackSelectionParameters.withAudioDescriptionPreference(
    requested: Boolean,
    clearAutomaticOverride: Boolean = false,
): TrackSelectionParameters {
    val flags = if (requested) {
        preferredAudioRoleFlags or C.ROLE_FLAG_DESCRIBES_VIDEO
    } else {
        preferredAudioRoleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO.inv()
    }
    if (flags == preferredAudioRoleFlags) return this
    val builder = buildUpon().setPreferredAudioRoleFlags(flags)
    // Only the engine's own temporary restoration override may be superseded by a new default.
    if (clearAutomaticOverride) builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
    return builder.build()
}

internal val TrackSelectionParameters.audioDescriptionPreferred: Boolean
    get() = (preferredAudioRoleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0

internal fun shouldRestoreAudioTrackAfterDescriptionPreferenceChange(
    explicitSelection: Boolean,
    capturedDescriptionPreference: Boolean,
    currentDescriptionPreference: Boolean,
): Boolean = explicitSelection || capturedDescriptionPreference == currentDescriptionPreference

internal fun Context.isSystemAudioDescriptionRequested(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Api33AudioDescription.read(this) == true

/**
 * One listener is owned by the active player lifecycle, on its application/main thread.
 * Read after registering to close the initial-read/registration gap. Re-read callbacks rather
 * than accepting a queued value, and ignore callbacks already queued after disposal.
 */
internal fun Context.observeSystemAudioDescription(onChanged: (Boolean) -> Unit): AutoCloseable =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Api33AudioDescription.observe(this, onChanged)
    } else {
        AutoCloseable { }
    }

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object Api33AudioDescription {
    private fun manager(context: Context): AccessibilityManager? =
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager

    private fun read(manager: AccessibilityManager): Boolean? =
        try {
            manager.isAudioDescriptionRequested
        } catch (_: RuntimeException) {
            null
        }

    fun read(context: Context): Boolean? = manager(context)?.let(::read)

    fun observe(context: Context, onChanged: (Boolean) -> Unit): AutoCloseable {
        val manager = manager(context) ?: return AutoCloseable { }
        var active = true
        fun publish() {
            if (active) read(manager)?.let(onChanged)
        }
        val listener = AccessibilityManager.AudioDescriptionRequestedChangeListener { publish() }
        val registered = try {
            manager.addAudioDescriptionRequestedChangeListener(context.mainExecutor, listener)
            true
        } catch (_: RuntimeException) {
            false
        }
        publish()
        return AutoCloseable {
            if (active) {
                active = false
                if (registered) {
                    try {
                        manager.removeAudioDescriptionRequestedChangeListener(listener)
                    } catch (_: RuntimeException) {
                        // The callback has already been fenced off from the disposed player.
                    }
                }
            }
        }
    }
}
