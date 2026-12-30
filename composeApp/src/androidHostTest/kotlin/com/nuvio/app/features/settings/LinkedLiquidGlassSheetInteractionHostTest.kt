package com.nuvio.app.features.settings

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.encodeLiquidGlassSurfaceSettings
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import com.nuvio.app.features.membership.MemberAccessRepository
import com.nuvio.app.features.membership.MemberAssetStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.navigation.LocalUseNativeNavigation
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Real Appearance sheet, local preview, production repository and isolated ready profile lease. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w900dp-h1200dp-port")
class LinkedLiquidGlassSheetInteractionHostTest {
    @get:Rule val compose = createComposeRule()

    private val group = LiquidGlassSurfaceGroup.STREAM_PICKER
    private val selected = LiquidGlassSurface.STREAM_FILTERS
    private val observationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val observed = Collections.synchronizedList(mutableListOf<LiquidGlassSurfacesSettings>())

    @BeforeTest
    fun initialize() {
        ProfileRepository.clearInMemory()
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_theme_settings", Context.MODE_PRIVATE).edit().clear().commit()
        ThemeSettingsStorage.initialize(context)
        ThemeSettingsStorage.clearCustomSettingsBackgroundImage()
        ThemeSettingsStorage.clearCustomLibraryCloudBackgroundImage()
        MemberAssetStorage.initialize(context)
        MemberAccessRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
        selectCurrentLocalOwner()
        ThemeSettingsRepository.ensureLoaded()
        observationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            ThemeSettingsRepository.liquidGlassSurfaceSettings.collect { observed.add(it) }
        }
    }

    @AfterTest
    fun cleanup() {
        observationScope.cancel()
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsStorage.clearCustomSettingsBackgroundImage()
        ThemeSettingsStorage.clearCustomLibraryCloudBackgroundImage()
        MemberAccessRepository.clearLocalState()
        ProfileRepository.clearInMemory()
    }

    private fun selectCurrentLocalOwner() {
        // Same isolated actual local gate approach as DebridResolverSettingsBoundaryTest:
        // do not start all profile repositories or any account/network reload in a UI fixture.
        val gate = ProfileRepository::class.java.getDeclaredField("settingsOwnership")
            .apply { isAccessible = true }.get(ProfileRepository) as ProfileSettingsOwnership
        val owner = gate.beginSelection(ProfileRepository.activeProfileId) {}
        assertTrue(gate.finishSelection(owner))
        assertEquals(owner, ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId))
    }

    private fun state() = ThemeSettingsRepository.liquidGlassSurfaceSettings.value
    private fun emissions(): List<LiquidGlassSurfacesSettings> = synchronized(observed) { observed.toList() }

    private fun fixture() {
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalUseNativeNavigation provides false) {
                    NuvioScreen(modifier = Modifier.testTag("appearance_glass_fixture")) {
                        appearanceSettingsContent(
                            isTablet = true,
                            selectedTheme = AppTheme.WHITE,
                            onThemeSelected = {},
                            amoledEnabled = false,
                            onAmoledToggle = {},
                            appIconState = AppIconSettingsState(),
                            onAppIconSelected = {},
                            onAppIconFailureDismissed = {},
                            selectedAppLanguage = AppLanguage.DEVICE,
                            onAppLanguageSelected = {},
                        )
                    }
                }
            }
        }
    }

    private fun openSheet() {
        compose.onNodeWithTag("appearance_glass_fixture")
            .performScrollToNode(hasText("Customize Liquid Glass"))
        compose.onNodeWithText("Customize Liquid Glass").performClick()
        compose.waitForIdle()
    }

    private fun openStreamsGroup(): () -> Boolean {
        // At the root only the sheet's lazy list contains these group titles. Scroll
        // the actual list to Streams (intro=0, Detail page=1, Streams=2).
        val root = compose.onNode(
            hasScrollToIndexAction() and hasAnyDescendant(
                hasText("Detail page") or hasText("Streams") or hasText("Category header"),
            ),
            useUnmergedTree = true,
        )
        root.performScrollToIndex(2)
        val title = compose.onNodeWithText("Streams", useUnmergedTree = true)
        title.assertIsDisplayed()
        val bottom = title.fetchSemanticsNode().boundsInRoot.bottom
        val previews = compose.onAllNodesWithText("Preview")
        val nodes = previews.fetchSemanticsNodes()
        val index = nodes.indices.filter { nodes[it].boundsInRoot.top >= bottom }
            .minByOrNull { nodes[it].boundsInRoot.top } ?: error("No Streams preview action below its title")
        val preview = previews[index]
        val retainedPreview = assertNotNull(preview.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        preview.performClick()
        compose.onNodeWithText("Streams preview").assertIsDisplayed()
        editorList().performScrollToIndex(2)
        return retainedPreview
    }

    private fun editorList() = compose.onNode(
        hasScrollToIndexAction() and hasAnyDescendant(hasText("Streams preview")),
        useUnmergedTree = true,
    )

    private fun link() {
        compose.onNodeWithText("Edit together").performScrollTo().assertIsOff().performClick()
        compose.onNodeWithText("Edit together").assertIsOn()
    }

    private fun sliderAction(): (Float) -> Boolean {
        val slider = compose.onNodeWithContentDescription("Tint opacity")
        slider.performScrollTo().assertIsDisplayed()
        return assertNotNull(slider.fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
    }

    private fun expected(
        previous: LiquidGlassSurfacesSettings,
        selectedOverrides: com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides,
    ): LiquidGlassSurfacesSettings = applyLinkedLiquidGlassSurfaceUpdates(
        previous, linkedLiquidGlassSurfaceUpdates(
            group, selected, previous, selectedOverrides, isLiquidRefractionSupported(),
        ),
    )

    @Test
    fun realLinkAndSliderPublishOnceAndStaleGroupOrClosingSheetCannotEditAfterSave() {
        fixture()
        openSheet()
        val retainedRootPreview = openStreamsGroup()
        val oldUnlinked = compose.onNodeWithText("Edit together").performScrollTo().assertIsOff()
        val oldLink = assertNotNull(oldUnlinked.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val oldBack = assertNotNull(compose.onNodeWithContentDescription("Back").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val beforeAba = state()
        val beforeAbaCount = emissions().size
        // Retained actual UI callbacks leave and reopen the same group in one
        // main turn before a new composition can publish different names.
        compose.runOnIdle {
            assertTrue(oldBack())
            assertTrue(retainedRootPreview())
            assertTrue(oldLink())
            assertEquals(beforeAba, state())
            assertEquals(beforeAbaCount, emissions().size)
        }
        compose.onNodeWithText("Streams preview").assertIsDisplayed()
        compose.onNodeWithText("Edit together").assertIsOff()
        val beforeLink = state()
        val diskBefore = ThemeSettingsStorage.loadLiquidGlassSurfaceSettings()
        val beforeLinkCount = emissions().size
        val linked = expected(beforeLink, beforeLink.forSurface(selected))
        link()
        compose.runOnIdle {
            assertEquals(linked, state())
            assertEquals(linked, LiquidGlassSettings.surfaceOverrides)
            assertEquals(beforeLinkCount + 1, emissions().size)
            assertEquals(diskBefore, ThemeSettingsStorage.loadLiquidGlassSurfaceSettings())
        }

        val progress = sliderAction()
        val beforeSliderCount = emissions().size
        val changed = expected(linked, linked.forSurface(selected).copy(tintOpacity = 0.75f))
        compose.runOnIdle { assertTrue(progress(0.75f)) }
        compose.runOnIdle {
            assertEquals(changed, state())
            assertEquals(changed, LiquidGlassSettings.surfaceOverrides)
            assertEquals(beforeSliderCount + 1, emissions().size)
            assertEquals(diskBefore, ThemeSettingsStorage.loadLiquidGlassSurfaceSettings())
        }

        // Reopening the very same group in the same sheet is a new control lifetime.
        val retiredGroupProgress = sliderAction()
        compose.onNodeWithContentDescription("Back").performClick()
        openStreamsGroup()
        link() // already equal; accepted link toggle is a publication no-op.
        val afterReopenCount = emissions().size
        compose.runOnIdle {
            assertTrue(retiredGroupProgress(0.15f))
            assertEquals(changed, state())
            assertEquals(afterReopenCount, emissions().size)
        }

        // Invoke the real Done semantics and a queued slider semantics in the same
        // main turn, before the asynchronous bottom-sheet hide has completed.
        val closingProgress = sliderAction()
        editorList().performScrollToIndex(3)
        val done = assertNotNull(compose.onNodeWithText("Done").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            assertTrue(done())
            assertTrue(closingProgress(0.9f))
            assertEquals(changed, state())
            assertEquals(encodeLiquidGlassSurfaceSettings(changed), ThemeSettingsStorage.loadLiquidGlassSurfaceSettings())
            assertEquals(afterReopenCount, emissions().size)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Streams preview").assertDoesNotExist()
        // Even after the next sheet opens, a previous sheet's linked callback is retired.
        openSheet()
        openStreamsGroup()
        link()
        val afterSheetReopenCount = emissions().size
        compose.runOnIdle {
            assertTrue(closingProgress(0.2f))
            assertEquals(changed, state())
            assertEquals(afterSheetReopenCount, emissions().size)
        }
    }

    @Test
    fun realLinkedSliderCannotPublishAfterSameIndexProfileOwnerIsRevoked() {
        fixture()
        openSheet()
        openStreamsGroup()
        link()
        val before = state()
        val count = emissions().size
        val progress = sliderAction()
        compose.runOnIdle {
            // Same numeric profile, fresh ready ownership; no unrelated profile network reload.
            selectCurrentLocalOwner()
            assertTrue(progress(0.8f))
            assertEquals(before, state())
            assertEquals(before, LiquidGlassSettings.surfaceOverrides)
            assertEquals(count, emissions().size)
        }
    }
}
