package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonFilmographyFilterControlTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun adaptiveControlHasAccessibleSingleSelectionAtTwoHundredPercentAndResetsForNewOwner() {
        val owner = mutableStateOf("person-owner-a")
        val observed = mutableListOf<PersonFilmographyKind>()
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.width(272.dp).testTag("filmography-filter-host")) {
                        val selection = rememberPersonFilmographySelection(owner.value, canFilter = true)
                        PersonFilmographyFilterControl(
                            canFilter = true,
                            selected = selection.value,
                            onSelect = { selection.value = it; observed += it },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("All types").assertIsDisplayed().assertHasClickAction().assertIsSelected()
        compose.onNodeWithText("Movies").assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithText("Movies").assertIsSelected()
        compose.onNodeWithText("Series").assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithText("Series").assertIsSelected()
        compose.runOnIdle {
            assertEquals(listOf(PersonFilmographyKind.Movies, PersonFilmographyKind.Series), observed)
            owner.value = "person-owner-b"
        }
        compose.onNodeWithText("All types").assertIsSelected()
        assertContainedControls()
        capture("narrow-large-text")
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h720dp")
    fun actualPhonePersonPageFiltersEveryExistingRailAtLargeText() = verifyActualRails("phone")

    @Test
    @Config(qualifiers = "en-rUS-w1000dp-h800dp")
    fun actualTabletPersonPageFiltersEveryExistingRailAtLargeText() = verifyActualRails("tablet")

    @OptIn(ExperimentalSharedTransitionApi::class)
    private fun verifyActualRails(layout: String) {
        val movie = MetaPreview("fixture-movie", "movie", "Fixture past movie", rawReleaseDate = "2000-01-01")
        val series = MetaPreview("fixture-series", "series", "Fixture future series", rawReleaseDate = "2999-01-01")
        val person = PersonDetail(
            tmdbId = 0,
            name = "Fixture performer",
            biography = null,
            birthday = null,
            deathday = null,
            placeOfBirth = null,
            profilePhoto = null,
            knownFor = null,
            movieCredits = listOf(movie),
            tvCredits = listOf(series),
        )
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.fillMaxSize().testTag("person-filmography-screen")) {
                        PersonDetailContent(
                            person = person,
                            // Even a partial provider order must retain the movie in Credits.
                            providerOrderedKeys = listOf(series.stableKey()),
                            filmographyIdentity = "fixture-$layout",
                            watchedKeys = emptySet(),
                            onOpenMeta = {},
                            avatarTransitionKey = "fixture-person-avatar",
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("All types").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Latest").assertExists()
        compose.onNodeWithText("Upcoming").assertExists()
        compose.onNodeWithText("Movies").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Movies").assertIsSelected()
        compose.onNodeWithText("Latest").assertExists()
        compose.onNodeWithText("Upcoming").assertDoesNotExist()
        val movieMatcher = hasText(movie.name) or hasContentDescription(movie.name, substring = true)
        val seriesMatcher = hasText(series.name) or hasContentDescription(series.name, substring = true)
        assertTrue(compose.onAllNodes(movieMatcher).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(seriesMatcher).fetchSemanticsNodes().isEmpty())
        capture("$layout-screen-movies", "person-filmography-screen")
        compose.onNodeWithText("Series").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Series").assertIsSelected()
        compose.onNodeWithText("Latest").assertDoesNotExist()
        compose.onNodeWithText("Upcoming").assertExists()
        assertTrue(compose.onAllNodes(movieMatcher).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(seriesMatcher).fetchSemanticsNodes().isNotEmpty())
        capture("$layout-screen-series", "person-filmography-screen")
        compose.onNodeWithText("All types").performScrollTo().performClick()
        compose.onNodeWithText("All types").assertIsSelected()
        compose.onNodeWithText("Latest").assertExists()
        compose.onNodeWithText("Upcoming").assertExists()
    }

    private fun assertContainedControls() {
        val host = compose.onNodeWithTag("filmography-filter-host").fetchSemanticsNode().boundsInRoot
        val controls = listOf("All types", "Movies", "Series").map {
            compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot
        }
        assertTrue(controls.all { it.left >= host.left && it.right <= host.right && it.top >= host.top && it.bottom <= host.bottom })
        for (i in controls.indices) {
            for (j in i + 1 until controls.size) {
                val a = controls[i]
                val b = controls[j]
                assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
            }
        }
    }

    private fun capture(name: String, tag: String = "filmography-filter-host") {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "person-filmography-filter-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    @Test
    fun emptyLoadingOrSingleKindCreatesNoFilterChrome() {
        val canFilter = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                val selection = rememberPersonFilmographySelection("current-person", canFilter.value)
                PersonFilmographyFilterControl(canFilter.value, selection.value, { selection.value = it })
            }
        }
        compose.onNodeWithText("All types").assertDoesNotExist()
        compose.onNodeWithText("Movies").assertDoesNotExist()
        compose.onNodeWithText("Series").assertDoesNotExist()
        compose.runOnIdle { canFilter.value = true }
        compose.onNodeWithText("All types").assertIsSelected()
        compose.onNodeWithText("Movies").performClick()
        compose.runOnIdle { canFilter.value = false }
        compose.onNodeWithText("Movies").assertDoesNotExist()
        compose.runOnIdle { canFilter.value = true }
        compose.onNodeWithText("All types").assertIsSelected()
    }
}
