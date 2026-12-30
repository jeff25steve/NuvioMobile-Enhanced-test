@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.content.ContextWrapper
import android.view.accessibility.AccessibilityManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioDescriptionTrackPreferenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val main = audio("main", "en", C.ROLE_FLAG_MAIN, C.SELECTION_FLAG_DEFAULT)
    private val described = audio("described", "en", C.ROLE_FLAG_DESCRIBES_VIDEO)
    private val french = audio("french", "fr", C.ROLE_FLAG_DESCRIBES_VIDEO)
    private val commentary = audio("commentary", "en", C.ROLE_FLAG_COMMENTARY)
    private val base = TrackSelectionParameters.Builder(context)
        .setPreferredAudioLanguage("en")
        .build()

    @Test
    fun actualSelectionFollowsSystemRoleAndPreservesExplicitLanguagePriority() {
        val groups = arrayOf(main, described, french, commentary)
        assertEquals("main", selected(base.withAudioDescriptionPreference(false), *groups))
        assertEquals("described", selected(base.withAudioDescriptionPreference(true), *groups))
        assertEquals("main", selected(base.withAudioDescriptionPreference(true)
            .withAudioDescriptionPreference(false), *groups))
        assertEquals("french", selected(base.buildUpon().setPreferredAudioLanguage("fr")
            .build().withAudioDescriptionPreference(true), *groups))
        // An unknown foreign-language description must not displace a requested-language main track.
        assertEquals("main", selected(base.withAudioDescriptionPreference(true), main, french))
    }

    @Test
    fun missingOrUnsupportedDescriptionLeavesPlayableAudioSelected() {
        assertEquals("main", selected(base.withAudioDescriptionPreference(true), main, commentary))
        assertEquals("main", selected(base.withAudioDescriptionPreference(true), main, described,
            unsupportedId = "described"))
        assertEquals("described", selected(base.withAudioDescriptionPreference(false), described))
    }

    @Test
    fun manualOverrideWinsButAnAutomaticReloadOverrideCanBeReleased() {
        val explicit = base.buildUpon().setOverrideForType(TrackSelectionOverride(main, 0)).build()
        assertEquals("main", selected(explicit.withAudioDescriptionPreference(true), main, described))
        val automatic = explicit.withAudioDescriptionPreference(true, clearAutomaticOverride = true)
        assertFalse(automatic.overrides.containsKey(main))
        assertEquals("described", selected(automatic, main, described))
        assertSame(automatic, automatic.withAudioDescriptionPreference(true, clearAutomaticOverride = true))
    }

    @Test
    fun sameSettingDoesNotInvalidateAndOtherPreferencesRemainUnchanged() {
        val text = TrackGroup("caption", Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).build())
        val parameters = base.buildUpon()
            .setPreferredTextLanguage("fr")
            .setPreferredAudioRoleFlags(C.ROLE_FLAG_MAIN)
            .setOverrideForType(TrackSelectionOverride(text, 0))
            .build()
        assertSame(parameters, parameters.withAudioDescriptionPreference(false))
        val enabled = parameters.withAudioDescriptionPreference(true)
        assertEquals(C.ROLE_FLAG_MAIN or C.ROLE_FLAG_DESCRIBES_VIDEO, enabled.preferredAudioRoleFlags)
        assertEquals(parameters.preferredAudioLanguages, enabled.preferredAudioLanguages)
        assertEquals(parameters.preferredTextLanguages, enabled.preferredTextLanguages)
        assertEquals(parameters.overrides, enabled.overrides)
        assertEquals(parameters, enabled.withAudioDescriptionPreference(false))
    }

    @Test
    fun pendingReloadRespectsChangedRoleButKeepsExplicitChoice() {
        assertTrue(shouldRestoreAudioTrackAfterDescriptionPreferenceChange(true, false, true))
        assertTrue(shouldRestoreAudioTrackAfterDescriptionPreferenceChange(false, true, true))
        assertFalse(shouldRestoreAudioTrackAfterDescriptionPreferenceChange(false, false, true))
        assertFalse(shouldRestoreAudioTrackAfterDescriptionPreferenceChange(false, true, false))
    }

    @Test
    @Config(sdk = [32])
    fun olderAndroidDoesNotReadOrRegisterUnsupportedPlatformApi() {
        assertFalse(context.isSystemAudioDescriptionRequested())
        val registration = context.observeSystemAudioDescription { error("Unexpected API32 callback") }
        registration.close()
    }

    @Test
    fun observerReadsInitialAndLatestSettingAndRejectsLateCallbackAfterClose() {
        val manager = mockk<AccessibilityManager>()
        val listener = slot<AccessibilityManager.AudioDescriptionRequestedChangeListener>()
        var requested = false
        every { manager.isAudioDescriptionRequested } answers { requested }
        every { manager.addAudioDescriptionRequestedChangeListener(any(), capture(listener)) } returns Unit
        every { manager.removeAudioDescriptionRequestedChangeListener(any()) } returns true
        val ownerContext = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.ACCESSIBILITY_SERVICE) manager else super.getSystemService(name)
        }
        val updates = mutableListOf<Boolean>()
        val registration = ownerContext.observeSystemAudioDescription { updates.add(it) }
        requested = true
        // Event is stale: the observer must use the current setting rather than a queued value.
        listener.captured.onAudioDescriptionRequestedChanged(false)
        registration.close()
        requested = false
        listener.captured.onAudioDescriptionRequestedChanged(false)
        registration.close()
        assertEquals(listOf(false, true), updates)
        verify(exactly = 1) { manager.removeAudioDescriptionRequestedChangeListener(listener.captured) }
    }

    private fun selected(
        parameters: TrackSelectionParameters,
        vararg groups: TrackGroup,
        unsupportedId: String? = null,
    ): String? {
        // Exercise the real pinned selector, not a local imitation of its comparator.
        val selector = DefaultTrackSelector(context, parameters)
        selector.init({}, DefaultBandwidthMeter.Builder(context).build())
        try {
            val result = selector.selectTracks(
                arrayOf(object : RendererCapabilities {
                    override fun getName() = "Audio description fixture"
                    override fun getTrackType() = C.TRACK_TYPE_AUDIO
                    override fun supportsFormat(format: Format) = RendererCapabilities.create(
                        if (format.id == unsupportedId) C.FORMAT_UNSUPPORTED_TYPE else C.FORMAT_HANDLED,
                    )
                    override fun supportsMixedMimeTypeAdaptation() = RendererCapabilities.ADAPTIVE_NOT_SUPPORTED
                }),
                TrackGroupArray(*groups),
                MediaPeriodId("audio-description-fixture"),
                Timeline.EMPTY,
            )
            return result.selections.single()?.selectedFormat?.id
        } finally {
            selector.release()
        }
    }

    private fun audio(id: String, language: String, role: Int, selection: Int = 0) = TrackGroup(
        id,
        Format.Builder()
            .setId(id)
            .setLanguage(language)
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setChannelCount(2)
            .setSampleRate(48_000)
            .setRoleFlags(role)
            .setSelectionFlags(selection)
            .build(),
    )
}
