package com.nuvio.app.features.downloads

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DownloadStorageSortHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sortActionOnlyAppearsWhenThereIsARealChoice() {
        val count = mutableStateOf(1)
        compose.setContent {
            NuvioTheme {
                DownloadedSectionHeader(count.value, DownloadStorageOrder.Original) {}
            }
        }
        compose.onNodeWithText("Downloaded").assertIsDisplayed()
        compose.onNodeWithTag("downloads_storage_sort").assertDoesNotExist()
        compose.runOnIdle { count.value = 2 }
        compose.onNodeWithTag("downloads_storage_sort").assertIsDisplayed()
        compose.runOnIdle { count.value = 1 }
        compose.onNodeWithTag("downloads_storage_sort").assertDoesNotExist()
    }

    @Test
    fun compactLargeTextHeaderKeepsSortActionReachableAndSelectionExplicit() {
        val order = mutableStateOf(DownloadStorageOrder.Original)
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    Box(Modifier.width(272.dp)) {
                        DownloadedSectionHeader(3, order.value) { order.value = it }
                    }
                }
            }
        }
        val header = compose.onNodeWithTag("downloads_storage_sort_header")
        val title = compose.onNodeWithText("Downloaded")
        val trigger = compose.onNodeWithTag("downloads_storage_sort")
        title.assertIsDisplayed()
        trigger.assertIsDisplayed()
        assertTrue(title.fetchSemanticsNode().boundsInRoot.right <= trigger.fetchSemanticsNode().boundsInRoot.left,
            "The title and trailing sort action must not overlap")
        trigger.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Recently added"))
        trigger.performClick()
        compose.onNodeWithTag("downloads_storage_sort_original")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        compose.onNodeWithTag("downloads_storage_sort_largest").assertIsDisplayed()
        compose.onNodeWithTag("downloads_storage_sort_smallest").assertIsDisplayed()
        capture("menu-large-text", "downloads_storage_sort_menu")
        compose.onNodeWithTag("downloads_storage_sort_largest").performClick()
        compose.runOnIdle { assertEquals(DownloadStorageOrder.Largest, order.value) }
        trigger.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Largest first"))
        header.assertIsDisplayed()
        capture("header-large-text", "downloads_storage_sort_header")
        trigger.performClick()
        compose.onNodeWithTag("downloads_storage_sort_largest")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        compose.onNodeWithTag("downloads_storage_sort_original").performClick()
        compose.runOnIdle { assertEquals(DownloadStorageOrder.Original, order.value) }
    }

    private fun capture(name: String, tag: String) {
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        try {
            if (System.getenv("GITHUB_ACTIONS") == "true") {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "downloads-storage-sort-$name.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
        } finally { image.recycle() }
    }
}
