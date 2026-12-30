package com.nuvio.app.features.addons

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetadataAccessOwner
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddonDeclaredCapabilitiesHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h720dp")
    fun phoneInspectionNeverRendersRawManifestFieldsAtLargeText() = verifyInspection("phone")

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun tabletInspectionNeverRendersRawManifestFieldsAtLargeText() = verifyInspection("tablet")

    @Test
    fun currentRowAndOwnerMustRemainAdmittedAndPendingRowsHaveNoAction() {
        val first = fixture(enabled = true)
        val shown = mutableStateOf(first, referentialEqualityPolicy())
        val current = MutableStateFlow(AddonsUiState(listOf(first)))
        val ownerEpoch = MutableStateFlow("A")
        fun capture(): MetadataAccessOwner {
            val admitted = ownerEpoch.value
            return MetadataAccessOwner(admitted) { action ->
                if (ownerEpoch.value != admitted) false else { action(); true }
            }
        }
        var renderedGrant: AddonCapabilityRowGrant? = null
        compose.setContent {
            NuvioTheme {
                val grant = rememberAddonCapabilityRowGrant(
                    addon = shown.value,
                    rowKey = CapabilityRowIdentity(shown.value),
                    captureOwner = ::capture,
                    isCurrentRow = { row, owner ->
                        owner.readIfCurrent { current.value.addons.any { it === row } } == true
                    },
                    rowChanges = current,
                    ownerChanges = { ownerEpoch.map { Unit } },
                )
                SideEffect { renderedGrant = grant }
                AddonDeclaredCapabilitiesAction(grant)
            }
        }
        val action = compose.onNodeWithTag("addon-declared-capabilities-action")
        val sheet = compose.onNodeWithTag("addon-declared-capabilities-sheet")
        val firstClick = assertNotNull(renderedGrant)::open
        action.performClick()
        sheet.assertIsDisplayed()
        // Equal content in a new exact row publication cannot retain the previous grant.
        val equalReplacement = first.copy()
        compose.runOnIdle {
            current.value = AddonsUiState(listOf(equalReplacement, first.copy(manifestUrl = "https://example.invalid/other")))
            shown.value = equalReplacement
        }
        sheet.assertDoesNotExist()
        compose.runOnIdle { firstClick() }
        sheet.assertDoesNotExist()
        val oldClick = assertNotNull(renderedGrant)::open
        action.performClick()
        sheet.assertIsDisplayed()
        // New owner while old exact row still visible must not reopen that old publication.
        compose.runOnIdle { ownerEpoch.value = "B" }
        sheet.assertDoesNotExist()
        action.assertIsNotEnabled()
        compose.runOnIdle { oldClick() }
        sheet.assertDoesNotExist()

        val second = first.copy(enabled = false)
        compose.runOnIdle {
            current.value = AddonsUiState(listOf(second))
            shown.value = second
        }
        val newClick = assertNotNull(renderedGrant)::open
        action.performClick()
        sheet.assertIsDisplayed()
        // A closed action must also retire on removal rather than waiting for an open sheet.
        compose.runOnIdle { assertNotNull(renderedGrant).close() }
        sheet.assertDoesNotExist()
        compose.runOnIdle { current.value = AddonsUiState() }
        action.assertIsNotEnabled()
        sheet.assertDoesNotExist()
        compose.runOnIdle { newClick() }
        sheet.assertDoesNotExist()

        compose.runOnIdle { shown.value = second.copy(isRefreshing = true) }
        action.assertDoesNotExist()
        compose.runOnIdle { shown.value = second.copy(manifest = null) }
        action.assertDoesNotExist()
    }

    @Test
    fun heldPressCannotActivateAnEqualReplacementRow() {
        val first = fixture(enabled = true)
        val shown = mutableStateOf(first, referentialEqualityPolicy())
        val current = MutableStateFlow(AddonsUiState(listOf(first)))
        val owner = MetadataAccessOwner("fixture-owner") { action -> action(); true }
        compose.setContent {
            NuvioTheme {
                AddonDeclaredCapabilitiesAction(
                    addon = shown.value,
                    rowKey = CapabilityRowIdentity(shown.value),
                    captureOwner = { owner },
                    isCurrentRow = { row, admitted ->
                        admitted === owner && current.value.addons.any { it === row }
                    },
                    rowChanges = current,
                    ownerChanges = { current.map { Unit } },
                )
            }
        }
        val action = compose.onNodeWithTag("addon-declared-capabilities-action")
        val sheet = compose.onNodeWithTag("addon-declared-capabilities-sheet")
        action.assertIsDisplayed().performTouchInput { down(center) }
        val replacement = first.copy()
        compose.runOnIdle {
            current.value = AddonsUiState(listOf(replacement, first.copy(manifestUrl = "https://example.invalid/other")))
            shown.value = replacement
        }
        action.assertIsDisplayed().performTouchInput { up() }
        sheet.assertDoesNotExist()
        // A new press on the exact new rendered row is still functional.
        action.performClick()
        sheet.assertIsDisplayed()
    }

    private fun verifyInspection(layout: String) {
        val row = fixture(enabled = false)
        val current = MutableStateFlow(AddonsUiState(listOf(row)))
        val owner = MetadataAccessOwner("fixture-owner") { action -> action(); true }
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    AddonDeclaredCapabilitiesAction(
                        addon = row,
                        rowKey = CapabilityRowIdentity(row),
                        captureOwner = { owner },
                        isCurrentRow = { addon, admitted ->
                            admitted === owner && current.value.addons.any { it === addon }
                        },
                        rowChanges = current,
                        ownerChanges = { current.map { Unit } },
                    )
                }
            }
        }
        val action = compose.onNodeWithTag("addon-declared-capabilities-action").assertIsDisplayed().assertHasClickAction()
        action.performClick()
        val sheet = compose.onNodeWithTag("addon-declared-capabilities-sheet").assertIsDisplayed()
        compose.onNodeWithText("This add-on is disabled.").assertExists()
        compose.onNodeWithText("Catalog declarations: 1").assertExists()
        compose.onNodeWithText("Metadata").assertExists()
        compose.onNodeWithText("Movies").assertExists()
        val scrollBefore = sheet.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val top = capture("$layout-top", sheet)
        compose.onNodeWithText("Other resources").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Other type declarations: 1").assertExists()
        compose.onAllNodes(hasText(Secret, substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().also { assertTrue(it.isEmpty()) }
        val close = compose.onNodeWithText("Close").performScrollTo().assertIsDisplayed()
        val scrollRange = sheet.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        if (scrollRange.maxValue() > scrollBefore) assertTrue(scrollRange.value() > scrollBefore)
        val details = capture("$layout-details", sheet)
        if (scrollRange.value() > scrollBefore && top != null) assertNotEquals(top, details,
            "A scrolled actual dialog cannot have the same pixels as its previous position")
        close.performClick()
        sheet.assertDoesNotExist()
    }

    private fun fixture(enabled: Boolean) = ManagedAddon(
        manifestUrl = "https://example.invalid/$Secret/manifest.json",
        manifest = AddonManifest(
            id = Secret, name = Secret, description = Secret, version = Secret,
            logoUrl = "https://example.invalid/$Secret",
            resources = listOf(
                AddonResource("meta", listOf("movie", "person"), listOf(Secret)),
                AddonResource(Secret, listOf(Secret), listOf(Secret)),
            ),
            types = listOf("movie"),
            idPrefixes = listOf(Secret),
            catalogs = listOf(AddonCatalog(Secret, Secret, Secret, listOf(AddonExtraProperty(Secret, options = listOf(Secret))))),
            transportUrl = "https://example.invalid/$Secret/manifest.json",
        ),
        enabled = enabled,
    )

    private fun capture(layout: String, sheet: androidx.compose.ui.test.SemanticsNodeInteraction): String? {
        if (System.getenv("GITHUB_ACTIONS") != "true") return null
        compose.waitForIdle()
        sheet.assertIsDisplayed()
        // The Material3 sheet is a separate dialog window. Capture its own actual
        // root rather than the dim activity underneath a descendant's bounds.
        val dialog = compose.onNode(isDialog(), useUnmergedTree = true).assertIsDisplayed()
        val bitmap = dialog.captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            val file = File(dir, "addon-capabilities-$layout.png")
            file.outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            return MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        } finally { bitmap.recycle() }
    }

    private companion object {
        const val Secret = "PRIVATE_CREDENTIAL_FIXTURE"
    }
}
