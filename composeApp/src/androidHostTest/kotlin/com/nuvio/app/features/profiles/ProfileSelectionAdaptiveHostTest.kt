package com.nuvio.app.features.profiles

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileSelectionAdaptiveHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h740dp")
    fun narrowStandardKeepsEqualCardsAndUnclippedAvatars() =
        verify("phone-standard", 1f, LayoutDirection.Ltr, twoColumns = true)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h740dp")
    fun narrowLargeTextKeepsFullNamesAndAllActionsReachable() =
        verify("phone-large", 2f, LayoutDirection.Ltr, twoColumns = false)

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h390dp-land")
    fun compactTabletRtlLargeTextCanReachManageAndSignIn() =
        verify("compact-tablet-rtl", 2f, LayoutDirection.Rtl, twoColumns = true)

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h768dp")
    fun roomyTabletStandardKeepsExistingCardSize() =
        verify("tablet-standard", 1f, LayoutDirection.Ltr, twoColumns = true)

    private fun verify(layout: String, scale: Float, direction: LayoutDirection, twoColumns: Boolean) {
        val first = NuvioProfile(profileIndex = 1, name = "Cinema Night")
        val locked = NuvioProfile(profileIndex = 2, name = "Family Films", pinEnabled = true)
        val state = ProfileState(profiles = listOf(first, locked), isLoaded = true)
        val selected = mutableListOf<Pair<NuvioProfile, Offset>>()
        val edited = mutableListOf<NuvioProfile>()
        var added = 0
        var signedIn = 0
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = scale),
                    LocalLayoutDirection provides direction,
                ) {
                    // Real screen body, synthetic local profile publication. The public
                    // screen's existing account/remote avatar refresh is not invoked.
                    ProfileSelectionContent(
                        profileState = state,
                        onProfileSelected = { profile, center -> selected += profile to center },
                        onEditProfile = { edited += it },
                        onAddProfile = { added++ },
                        onSignInWithAccount = { signedIn++ },
                    )
                }
            }
        }
        val firstCard = compose.onNodeWithTag("profile-selection-card-1").performScrollTo().assertIsDisplayed()
        val firstBounds = firstCard.getUnclippedBoundsInRoot()
        val firstAvatar = compose.onNodeWithTag("profile-selection-avatar-1", useUnmergedTree = true)
            .assertIsDisplayed()
        val firstAvatarBounds = firstAvatar.getUnclippedBoundsInRoot()
        assertTrue(firstAvatarBounds.width >= 109.dp && firstAvatarBounds.height >= 109.dp)
        assertTrue(firstBounds.width >= 48.dp && firstBounds.height >= 48.dp)
        assertReadableText(first.name)

        val secondCard = compose.onNodeWithTag("profile-selection-card-2").performScrollTo().assertIsDisplayed()
        val secondBounds = secondCard.getUnclippedBoundsInRoot()
        val secondAvatar = compose.onNodeWithTag("profile-selection-avatar-2", useUnmergedTree = true).assertIsDisplayed()
        val secondAvatarBounds = secondAvatar.getUnclippedBoundsInRoot()
        assertTrue(secondAvatarBounds.width >= 109.dp && secondAvatarBounds.height >= 109.dp)
        assertTrue(secondBounds.width >= 48.dp && secondBounds.height >= 48.dp)
        assertTrue(abs((firstBounds.width - secondBounds.width).value) <= 1f)
        if (twoColumns) {
            assertTrue(firstBounds.right <= secondBounds.left || secondBounds.right <= firstBounds.left)
        } else {
            assertTrue(abs((firstBounds.left - secondBounds.left).value) <= 1f)
        }
        if (layout == "tablet-standard") assertTrue(abs(firstBounds.width.value - 150f) <= 1f)
        assertReadableText(locked.name)
        capture("$layout-profiles")

        firstCard.performScrollTo().assertHasClickAction()
        val expectedCenter = firstAvatar.fetchSemanticsNode().boundsInWindow.center
        firstCard.performClick()
        compose.runOnIdle {
            assertEquals(1, selected.size)
            assertSame(first, selected.single().first)
            assertTrue((selected.single().second - expectedCenter).getDistance() <= 2f)
        }

        val manage = compose.onNodeWithTag("profile-selection-manage").performScrollTo().assertIsDisplayed().assertHasClickAction()
        assertTrue(manage.getUnclippedBoundsInRoot().height >= 48.dp)
        capture("$layout-actions")
        manage.performClick()
        secondCard.performScrollTo().performClick()
        compose.runOnIdle { assertSame(locked, edited.single()) }
        val add = compose.onNodeWithTag("profile-selection-add").performScrollTo().assertIsDisplayed()
        assertTrue(add.getUnclippedBoundsInRoot().height >= 48.dp)
        add.performClick()
        compose.runOnIdle { assertEquals(1, added) }
        manage.performScrollTo().performClick()

        val signIn = compose.onNodeWithTag("profile-selection-sign-in").performScrollTo().assertIsDisplayed().assertHasClickAction()
        assertTrue(signIn.getUnclippedBoundsInRoot().height >= 48.dp)
        signIn.performClick()
        compose.runOnIdle { assertEquals(1, signedIn) }
        secondCard.performScrollTo().performClick()
        compose.onNodeWithText("Enter PIN").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, selected.size) }
    }

    private fun assertReadableText(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow, "$text must remain readable")
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "profile-selection-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}
