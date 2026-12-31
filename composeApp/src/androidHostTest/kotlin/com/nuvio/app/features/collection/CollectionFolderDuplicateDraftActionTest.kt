package com.nuvio.app.features.collection

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetadataAccessOwner
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionFolderDuplicateDraftActionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyExistingFolderShowsReadableActionAndCreatesUnsavedCopy() {
        val saved = CollectionFolder("saved", "Movies")
        val edited = saved.copy(title = "Edited movies")
        val initial = CollectionEditorUiState(
            isNew = false, collectionId = "collection", title = "Collection",
            folders = listOf(saved), isLoading = false,
            showFolderEditor = true, editingFolder = edited,
        )
        val slot = MutableStateFlow(initial)
        val owner = MetadataAccessOwner("test-owner") { action -> action(); true }
        val label = "Duplicate as new draft"
        var densityPx = 0f

        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    densityPx = LocalDensity.current.density
                    val state by slot.collectAsState()
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    ) {
                        CollectionFolderDuplicateDraftAction(state, true) { expected, title ->
                            check(slot.claimCollectionFolderDuplicateDraft(
                                expected, "new-id", title, owner, { true },
                            ))
                        }
                    }
                }
            }
        }

        val action = compose.onNode(hasText(label) and hasClickAction())
            .performScrollTo().assertIsDisplayed()
        assertTrue(action.fetchSemanticsNode().boundsInRoot.height >= 48f * densityPx)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(2f, layout.layoutInput.density.fontScale)
        assertTrue(!layout.didOverflowHeight && !layout.didOverflowWidth)

        val bitmap = action.captureToImage().asAndroidBitmap()
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.isDirectory || dir.mkdirs())
        File(dir, "collection-duplicate-draft-action-320-200.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        action.performClick()
        compose.runOnIdle {
            assertEquals(listOf(saved), slot.value.folders)
            assertEquals(edited.copy(id = "new-id", title = "Edited movies (copy)"), slot.value.editingFolder)
        }
        compose.onNodeWithText(label).assertDoesNotExist()
    }
}
