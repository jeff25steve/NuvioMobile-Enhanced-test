@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.nuvio.app.core.ui.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import java.util.Locale
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w800dp-h600dp")
class AudioTrackRoleEvidenceTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = mockk<ExoPlayer>()
    private val role = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun actualRoleFlagSeparatesIdenticalTechnicalLabelsAndKeepsTrackIdentity() {
        every { player.currentTracks } returns tracks(
            format("main", C.ROLE_FLAG_MAIN),
            format("described", C.ROLE_FLAG_DESCRIBES_VIDEO),
        )
        val list = AudioTrackCache().tracks(player, context)
        assertEquals(list[0].label, list[1].label)
        assertFalse(list[0].isAudioDescription)
        assertTrue(list[1].isAudioDescription)
        assertEquals(listOf("main", "described"), list.map { it.id })

        val selected = mutableStateOf(0)
        compose.setContent {
            NuvioTheme {
                AudioTrackModal(
                    visible = true,
                    audioTracks = list,
                    selectedIndex = selected.value,
                    onTrackSelected = { selected.value = it },
                    onDismiss = {},
                )
            }
        }
        compose.onNode(role and isSelected()).assertIsSelected()
        val described = compose.onNode(role and hasText("Audio description", substring = true))
        described.assertIsDisplayed().assertIsNotSelected()
        assertTrue(described.getUnclippedBoundsInRoot().height >= 48.dp)
        described.performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(1, selected.value) }
    }

    @Test
    fun changedRoleInvalidatesCacheWithoutChangingPersistentTechnicalLabel() {
        val cache = AudioTrackCache()
        val beforeTracks = tracks(format("same", C.ROLE_FLAG_MAIN))
        every { player.currentTracks } returns beforeTracks
        val before = cache.tracks(player, context)
        assertSame(before, cache.tracks(player, context))
        verify(exactly = 2) { player.currentTracks }
        every { player.currentTracks } returns tracks(format("same", C.ROLE_FLAG_DESCRIBES_VIDEO))
        val after = cache.tracks(player, context)
        assertFalse(before.single().isAudioDescription)
        assertTrue(after.single().isAudioDescription)
        assertEquals(before.single().label, after.single().label)
        assertEquals(before.single().id, after.single().id)
        assertSame(after, cache.tracks(player, context))
    }

    @Test
    fun immutableTrackSnapshotRefreshesAllActualTechnicalLabelsButKeepsUnchangedAudioRows() {
        val cache = AudioTrackCache()
        val base = format("same", C.ROLE_FLAG_MAIN).buildUpon()
            .setSampleMimeType("audio/x-fixture")
            .setCodecs("mp4a.40.2")
            .setAverageBitrate(128_000)
            .build()
        every { player.currentTracks } returns tracks(base)
        var previous = cache.tracks(player, context)
        val changes = listOf(
            base.buildUpon().setLabel("Provider alternate title").build(),
            base.buildUpon().setCodecs("ec-3").build(),
            base.buildUpon().setChannelCount(6).build(),
            base.buildUpon().setAverageBitrate(2_000_000).build(),
        )
        for (format in changes) {
            every { player.currentTracks } returns tracks(format)
            val actual = cache.tracks(player, context)
            assertNotEquals(previous.single().label, actual.single().label)
            assertEquals("same", actual.single().id)
            assertSame(actual, cache.tracks(player, context))
            // Return to the exact baseline before testing the next individual field.
            every { player.currentTracks } returns tracks(base)
            previous = cache.tracks(player, context)
        }

        val audio = tracks(base)
        every { player.currentTracks } returns audio
        val stable = cache.tracks(player, context)
        val video = Format.Builder().setId("video").setSampleMimeType(MimeTypes.VIDEO_H264).build()
        val subtitle = Format.Builder().setId("subtitle").setSampleMimeType(MimeTypes.TEXT_VTT).build()
        every { player.currentTracks } returns Tracks(audio.groups + listOf(
            Tracks.Group(TrackGroup("video", video), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
            Tracks.Group(TrackGroup("subtitle", subtitle), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
        ))
        assertSame(stable, cache.tracks(player, context))
    }

    @Test
    fun sameTracksRefreshActualDisplayAndResourceLocaleWithoutChangingIdentity() {
        val cache = AudioTrackCache()
        val snapshot = tracks(format("locale", C.ROLE_FLAG_MAIN))
        every { player.currentTracks } returns snapshot
        val previousDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY)
        try {
            val englishContext = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocales(LocaleList(Locale.US)) },
            )
            Locale.setDefault(Locale.Category.DISPLAY, Locale.US)
            val english = cache.tracks(player, englishContext)
            Locale.setDefault(Locale.Category.DISPLAY, Locale.FRANCE)
            val frenchDisplay = cache.tracks(player, englishContext)
            assertNotEquals(english.single().label, frenchDisplay.single().label)
            assertEquals(english.single().id, frenchDisplay.single().id)
            assertSame(frenchDisplay, cache.tracks(player, englishContext))

            val japaneseContext = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocales(LocaleList(Locale.JAPAN)) },
            )
            val japaneseResources = cache.tracks(player, japaneseContext)
            assertNotEquals(frenchDisplay.single().label, japaneseResources.single().label)
            assertTrue(japaneseResources.single().label.contains("ステレオ"))
            assertEquals(english.single().id, japaneseResources.single().id)
            assertSame(japaneseResources, cache.tracks(player, japaneseContext))
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previousDisplayLocale)
        }
    }

    @Test
    fun roleIsNotGuessedFromAnUntypedManifestLabel() {
        every { player.currentTracks } returns tracks(
            format("untyped", 0).buildUpon().setLabel("Audio description").build(),
        )
        val track = AudioTrackCache().tracks(player, context).single()
        assertFalse(track.isAudioDescription)
        assertTrue(track.label.contains("Audio description"))
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h740dp-port")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun actualRowRemainsReadableAndSelectableAtLargeTextInRtl() {
        val selected = mutableStateOf(false)
        var rowFontScale = 0f
        var rowDirection = LayoutDirection.Ltr
        compose.setContent {
            // NuvioTheme intentionally supplies its own fontScale=1 density.
            // Override inside that provider to actually exercise the 200% branch.
            NuvioTheme {
                val currentDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(currentDensity.density, 2f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    val actualScale = LocalDensity.current.fontScale
                    val actualDirection = LocalLayoutDirection.current
                    SideEffect { rowFontScale = actualScale; rowDirection = actualDirection }
                    Column(Modifier.width(232.dp).selectableGroup()) {
                        AudioTrackRow(
                            track = AudioTrack(7, "described", "English, 5.1 (E-AC-3)", "en",
                                isAudioDescription = true),
                            isSelected = selected.value,
                            onClick = { selected.value = true },
                        )
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(2f, rowFontScale)
            assertEquals(LayoutDirection.Rtl, rowDirection)
        }
        val row = compose.onNode(role and hasText("Audio description", substring = true))
        row.assertIsDisplayed().assertIsNotSelected()
        val bounds = row.getUnclippedBoundsInRoot()
        assertTrue(bounds.height >= 48.dp)
        captureRoleRow("unselected", row)
        fun assertLabelsFit() {
            for (label in listOf("Audio description", "English, 5.1 (E-AC-3)", "English")) {
                val textNode = compose.onNodeWithText(label, useUnmergedTree = true)
                val results = mutableListOf<TextLayoutResult>()
                textNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                val layout = results.single()
                assertFalse(layout.hasVisualOverflow,
                    "$label: size=${layout.size} lines=${layout.lineCount} " +
                        "paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height} " +
                        "constraints=${layout.layoutInput.constraints} " +
                        "widthOverflow=${layout.didOverflowWidth} heightOverflow=${layout.didOverflowHeight} " +
                        "bounds=${textNode.getUnclippedBoundsInRoot()}")
                textNode.assertIsDisplayed()
            }
        }
        assertLabelsFit()
        row.performClick().assertIsSelected()
        assertEquals(bounds.height, row.getUnclippedBoundsInRoot().height)
        assertTrue(row.getUnclippedBoundsInRoot().height >= 48.dp)
        captureRoleRow("selected", row)
        assertLabelsFit()
    }

    private fun captureRoleRow(name: String, row: SemanticsNodeInteraction) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val image = row.captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "audio-role-row-phone320-font200-rtl-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }

    @Test
    fun ordinaryTrackWithoutLanguageStillHasMinimumTouchTarget() {
        compose.setContent {
            NuvioTheme {
                Column(Modifier.width(232.dp).selectableGroup()) {
                    AudioTrackRow(
                        track = AudioTrack(8, "mono", "Mono (AAC)"),
                        isSelected = false,
                        onClick = {},
                    )
                }
            }
        }
        val row = compose.onNode(role and hasText("Mono (AAC)"))
        row.assertIsDisplayed().assertIsNotSelected()
        assertTrue(row.getUnclippedBoundsInRoot().height >= 48.dp)
    }

    private fun format(id: String, role: Int) = Format.Builder()
        .setId(id)
        .setLanguage("en")
        .setSampleMimeType(MimeTypes.AUDIO_AAC)
        .setChannelCount(2)
        .setSampleRate(48_000)
        .setRoleFlags(role)
        .build()

    private fun tracks(vararg formats: Format) = Tracks(formats.mapIndexed { index, format ->
        Tracks.Group(TrackGroup("group-$index", format), false, intArrayOf(C.FORMAT_HANDLED),
            booleanArrayOf(index == 0))
    })
}
