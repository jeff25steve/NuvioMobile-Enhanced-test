package com.nuvio.app.features.downloads

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import org.jetbrains.compose.resources.stringResource
import java.io.File
import kotlin.math.pow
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
                HeaderInDownloadsScreen(count.value, DownloadStorageOrder.Original) {}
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
        var expectedBackground = 0
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                val background = MaterialTheme.nuvio.colors.background.toArgb()
                SideEffect { expectedBackground = background }
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    HeaderInDownloadsScreen(3, order.value) { order.value = it }
                }
            }
        }
        val header = compose.onNodeWithTag("downloads_storage_sort_header")
        val title = compose.onNodeWithText("Downloaded")
        val trigger = compose.onNodeWithTag("downloads_storage_sort")
        title.assertIsDisplayed()
        trigger.assertIsDisplayed()
        capture("screen-initial-large-text", compose.onRoot())
        val target = trigger.getUnclippedBoundsInRoot()
        assertTrue(target.width >= 48.dp && target.height >= 48.dp,
            "Sort target must remain at least 48dp in both dimensions, actual $target")
        assertTitleInk(title, expectedBackground)
        assertTrue(title.fetchSemanticsNode().boundsInRoot.right <= trigger.fetchSemanticsNode().boundsInRoot.left,
            "The title and trailing sort action must not overlap")
        trigger.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Recently added"))
        trigger.performClick()
        compose.onNodeWithTag("downloads_storage_sort_original")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        compose.onNodeWithTag("downloads_storage_sort_largest").assertIsDisplayed()
        compose.onNodeWithTag("downloads_storage_sort_smallest").assertIsDisplayed()
        capture("menu-large-text", compose.onNodeWithTag("downloads_storage_sort_menu"))
        compose.onNodeWithTag("downloads_storage_sort_largest").performClick()
        compose.runOnIdle { assertEquals(DownloadStorageOrder.Largest, order.value) }
        trigger.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Largest first"))
        header.assertIsDisplayed()
        assertTitleInk(title, expectedBackground)
        capture("header-large-text", header)
        capture("screen-large-text", compose.onRoot())
        trigger.performClick()
        compose.onNodeWithTag("downloads_storage_sort_largest")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        compose.onNodeWithTag("downloads_storage_sort_original").performClick()
        compose.runOnIdle { assertEquals(DownloadStorageOrder.Original, order.value) }
    }

    @Composable
    private fun HeaderInDownloadsScreen(
        count: Int,
        order: DownloadStorageOrder,
        onOrderSelected: (DownloadStorageOrder) -> Unit,
    ) {
        // Use the real downloads screen shell, including its theme background
        // and sticky header, without starting the downloader or repositories.
        NuvioScreen {
            stickyHeader {
                NuvioScreenHeader(
                    title = stringResource(Res.string.compose_settings_root_downloads_title),
                    onBack = {},
                )
            }
            item(key = "downloaded_header", contentType = "downloads_section_header") {
                Box(Modifier.width(272.dp)) {
                    DownloadedSectionHeader(count, order, onOrderSelected)
                }
            }
        }
    }

    private fun assertTitleInk(title: SemanticsNodeInteraction, expectedBackground: Int) {
        val image = title.captureToImage().asAndroidBitmap()
        try {
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            val actualBackground = pixels.count { it == expectedBackground }
            val backgroundLuminance = relativeLuminance(expectedBackground)
            val readableInk = pixels.count { pixel ->
                if (Color.alpha(pixel) != 255 || pixel == expectedBackground) false
                else {
                    val luminance = relativeLuminance(pixel)
                    (maxOf(luminance, backgroundLuminance) + 0.05) /
                        (minOf(luminance, backgroundLuminance) + 0.05) >= 4.5
                }
            }
            assertTrue(actualBackground >= maxOf(8, pixels.size / 100),
                "Actual screen background missing from title capture: $actualBackground/${pixels.size}")
            assertTrue(readableInk >= maxOf(8, pixels.size / 100),
                "Actual title has insufficient readable ink: $readableInk/${pixels.size}")
        } finally { image.recycle() }
    }

    private fun relativeLuminance(pixel: Int): Double {
        fun linear(channel: Int): Double {
            val component = channel / 255.0
            return if (component <= 0.04045) component / 12.92 else
                ((component + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(Color.red(pixel)) +
            0.7152 * linear(Color.green(pixel)) +
            0.0722 * linear(Color.blue(pixel))
    }

    private fun capture(name: String, node: SemanticsNodeInteraction) {
        val image = node.captureToImage().asAndroidBitmap()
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
