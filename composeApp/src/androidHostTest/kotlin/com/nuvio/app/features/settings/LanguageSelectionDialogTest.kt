package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetadataAccessOwner
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LanguageSelectionDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h720dp")
    fun phoneLargeTextOpensOnSelectedLanguageAndFiltersWithoutWriting() = verifyLongList("phone", LayoutDirection.Ltr)

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun tabletLargeTextRtlFiltersExactCodesAndRestoresSelection() = verifyLongList("tablet-rtl", LayoutDirection.Rtl)

    @Test
    @Config(qualifiers = "en-rUS-w720dp-h390dp-land")
    fun compactLandscapeLargeTextKeepsSearchChoiceAndDoneReachable() = verifyLongList("compact-rtl", LayoutDirection.Rtl)

    @Test
    fun shortListKeepsSimpleChooserAndRevokedDialogCannotWrite() {
        val options = listOf(LanguageSelectionOption(null, "None"), LanguageSelectionOption("en", "English"))
        val shown = mutableStateOf(true)
        val ownerEpoch = MutableStateFlow(1)
        val values = mutableListOf<String?>()
        fun capture(): MetadataAccessOwner {
            val admitted = ownerEpoch.value
            return MetadataAccessOwner(admitted) { action ->
                if (ownerEpoch.value != admitted) false else { action(); true }
            }
        }
        compose.setContent {
            NuvioTheme {
                if (shown.value) LanguageSelectionDialog(
                    title = "Language", options = options, selectedValue = null,
                    onSelect = { values += it; shown.value = false },
                    onDismiss = { shown.value = false },
                    captureOwner = ::capture,
                    ownerChanges = { ownerEpoch.map { Unit } },
                )
            }
        }
        compose.onNodeWithTag("language-selection-search").assertDoesNotExist()
        compose.onNodeWithText("None").assertIsSelected()
        val oldClick = assertNotNull(compose.onNodeWithText("English").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle { ownerEpoch.value = 2 }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { oldClick(); assertTrue(values.isEmpty()); shown.value = true }
        compose.onNodeWithText("English").performClick()
        compose.runOnIdle { assertEquals(listOf("en"), values) }
    }

    private fun verifyLongList(layout: String, direction: LayoutDirection) {
        val options = listOf(
            LanguageSelectionOption(null, "None"),
            LanguageSelectionOption("device", "Device language"),
            LanguageSelectionOption("forced", "Forced subtitles"),
            LanguageSelectionOption("ar", "العربية"),
            LanguageSelectionOption("pt", "Portuguese (Portugal)"),
            LanguageSelectionOption("pt-BR", "Portuguese (Brazil)"),
        ) + List(18) { LanguageSelectionOption("code-$it", "Fixture language $it") } +
            LanguageSelectionOption("ja", "Japanese")
        val shown = mutableStateOf(true)
        val chosen = mutableListOf<String?>()
        val ownerEpoch = MutableStateFlow(1)
        val owner = MetadataAccessOwner(Any()) { action -> action(); true }
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 2f),
                    LocalLayoutDirection provides direction,
                ) {
                    if (shown.value) LanguageSelectionDialog(
                        title = "Language", options = options, selectedValue = "ja",
                        onSelect = { chosen += it; shown.value = false },
                        onDismiss = { shown.value = false },
                        captureOwner = { owner },
                        ownerChanges = { ownerEpoch.map { Unit } },
                    )
                }
            }
        }
        val search = compose.onNodeWithTag("language-selection-search").assertIsDisplayed()
        val selected = compose.onNodeWithText("Japanese").assertIsDisplayed().assertIsSelected()
        assertTrue(selected.getUnclippedBoundsInRoot().height >= 48.dp)
        assertReadableText("Japanese")
        compose.onNodeWithText("Done").assertIsDisplayed()
        assertReadableText("Done")
        val queued = assertNotNull(selected.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        capture("$layout-initial")
        search.performTextReplacement("pt-BR")
        search.performImeAction()
        compose.onNodeWithText("Portuguese (Brazil)").assertIsDisplayed()
        assertReadableText("Portuguese (Brazil)")
        compose.onNodeWithText("Portuguese (Portugal)").assertDoesNotExist()
        compose.runOnIdle { queued(); assertTrue(chosen.isEmpty()) }
        capture("$layout-filtered")
        search.performTextReplacement("unlisted-language")
        compose.onNodeWithText("No matching languages").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("Japanese").assertIsDisplayed().assertIsSelected()
        search.performTextReplacement("العرب")
        compose.onNodeWithText("العربية").assertIsDisplayed()
        assertReadableText("العربية")
        search.performTextReplacement("forced")
        compose.onNodeWithText("Forced subtitles").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("forced"), chosen); shown.value = true }
        // Reopening never retains a prior query. The original explicit None row is reachable.
        compose.onNodeWithText("Japanese").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("language-selection-list").performScrollToIndex(0)
        compose.onNodeWithText("None").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("forced", null), chosen) }
    }

    private fun assertReadableText(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow, "$text must remain readable at large font")
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "language-selection-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
}
