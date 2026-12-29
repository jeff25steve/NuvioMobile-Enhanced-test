package com.nuvio.app.features.home.components

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TRAKT
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class HomeHeroMetaRowsTest {
    @get:Rule
    val compose = createComposeRule()

    private val movie = MetaPreview(
        id = "tt1",
        type = "movie",
        name = "Movie title",
        releaseInfo = "2026",
        imdbRating = "7.8",
        genres = listOf("Action"),
        runtime = "109 min",
    )

    @Test
    fun movieWithoutBadgesKeepsImdbOnTheFirstRow() {
        show(movie)

        compose.onNodeWithText("1h 49m").assertIsDisplayed()
        compose.onNodeWithText("2026").assertIsDisplayed()
        assertSameRow(compose.onNodeWithText("Movie"), compose.onNodeWithText("7.8"))
    }

    @Test
    fun languageAloneDoesNotPushMovieImdbOffThePrimaryRow() {
        show(movie.copy(language = "en"))

        compose.onNodeWithText("EN").assertIsDisplayed()
        assertSameRow(compose.onNodeWithText("Movie"), compose.onNodeWithText("7.8"))
        assertBelow(compose.onNodeWithText("EN"), compose.onNodeWithText("7.8"))
    }

    @Test
    fun compactMetadataKeepsRuntimeYearBadgesLanguageAndRatingVisible() {
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Box(Modifier.width(250.dp)) {
                    HomeHeroMetaRows(
                        compact = true,
                        item = movie.copy(
                            genres = listOf("Science Fiction"),
                            type = "series",
                            ageRating = "TV-MA",
                            status = "Ended",
                            language = "en",
                        ),
                        isTablet = false,
                        showImdbRating = true,
                        showMdbListRatings = false,
                    )
                }
            }
        }
        listOf("Series", "Science Fiction", "1h 49m", "2026", "TV-MA", "ENDED", "7.8", "EN").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        assertBelow(compose.onNodeWithText("7.8"), compose.onNodeWithText("Series"))
    }

    @Test
    fun regularMetadataWrapsLongReleaseDateWithoutHidingOtherFacts() {
        val rawRelease = "2026-09-29"
        val release = com.nuvio.app.core.format.formatReleaseDateForDisplay(rawRelease)
        show(movie.copy(genres = listOf("Science Fiction"), releaseInfo = rawRelease, language = "en"))

        listOf("Movie", "Science Fiction", "1h 49m", release, "7.8", "EN").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        assertBelow(compose.onNodeWithText("EN"), compose.onNodeWithText("7.8"))
    }

    @Test
    fun badgesMoveImdbToTheSecondRowWithLanguage() {
        show(
            movie.copy(
                type = "series",
                ageRating = "TV-MA",
                status = "Ended",
                language = "en",
            ),
        )

        compose.onNodeWithText("TV-MA").assertIsDisplayed()
        compose.onNodeWithText("ENDED").assertIsDisplayed()
        compose.onNodeWithText("EN").assertIsDisplayed()
        assertSameRow(compose.onNodeWithText("TV-MA"), compose.onNodeWithText("7.8"))
        assertBelow(compose.onNodeWithText("7.8"), compose.onNodeWithText("Series"))
    }

    @Test
    fun rawOutOfRangeRatingIsHiddenUntilValidMetadataArrives() {
        val item = mutableStateOf(movie.copy(imdbRating = "11"))
        compose.setContent {
            MaterialTheme {
                HomeHeroMetaRows(
                    item = item.value,
                    isTablet = false,
                    showImdbRating = true,
                    showMdbListRatings = false,
                )
            }
        }
        compose.onNodeWithText("Movie").assertIsDisplayed()
        compose.onNodeWithText("11.0").assertDoesNotExist()
        compose.runOnIdle { item.value = movie.copy(imdbRating = "10") }
        compose.onNodeWithText("10.0").assertIsDisplayed()
    }

    @Test
    fun overallRatingsSettingHidesImdb() {
        show(movie, showImdbRating = false)

        compose.onNodeWithText("Movie").assertIsDisplayed()
        compose.onNodeWithText("7.8").assertDoesNotExist()
    }

    @Test
    fun mdbListRatingsReplaceImdbAndShowAtMostThree() {
        val showRatings = mutableStateOf(true)
        val item = movie.copy(
            externalRatings = listOf(
                MetaExternalRating(PROVIDER_IMDB, 8.1),
                MetaExternalRating(PROVIDER_TMDB, 65.0),
                MetaExternalRating(PROVIDER_TRAKT, 70.0),
                MetaExternalRating(PROVIDER_TOMATOES, 90.0),
            ),
        )
        compose.setContent {
            MaterialTheme {
                HomeHeroMetaRows(
                    item = item,
                    isTablet = false,
                    showImdbRating = true,
                    showMdbListRatings = showRatings.value,
                )
            }
        }

        compose.onNodeWithText("7.8").assertDoesNotExist()
        compose.onNodeWithText("8.1").assertIsDisplayed()
        compose.onNodeWithText("65").assertIsDisplayed()
        compose.onNodeWithText("70").assertIsDisplayed()
        compose.onNodeWithText("90%").assertDoesNotExist()

        compose.runOnIdle { showRatings.value = false }
        compose.onNodeWithText("65").assertDoesNotExist()
        compose.onNodeWithText("7.8").assertIsDisplayed()
    }

    @Test
    fun narrowHeroPreservesTheRatingAndUsesTheFirstNonblankGenre() {
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Box(Modifier.width(250.dp).testTag("narrowHeroFacts")) {
                    HomeHeroMetaRows(
                        compact = true,
                        item = movie.copy(genres = listOf(" ", "Documentary")),
                        isTablet = false,
                        showImdbRating = true,
                        showMdbListRatings = false,
                    )
                }
            }
        }
        val parent = compose.onNodeWithTag("narrowHeroFacts").fetchSemanticsNode().boundsInRoot
        val nodes = listOf("Movie", "Documentary", "1h 49m", "2026", "7.8")
            .map { compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode() }
        val facts = nodes.map { it.boundsInRoot }
        nodes.forEach { node ->
            val bounds = node.boundsInRoot
            assertTrue(abs(bounds.width - node.size.width) <= 1f && abs(bounds.height - node.size.height) <= 1f,
                "Fact must not be clipped: $bounds")
            assertTrue(bounds.left >= parent.left - 1f && bounds.right <= parent.right + 1f,
                "Fact must stay within the narrow hero width: $bounds")
        }
        facts.zipWithNext().forEach { (previous, next) ->
            val nextRow = next.center.y > previous.center.y + 2f
            val sameRowAfter = abs(next.center.y - previous.center.y) <= 2f && next.left >= previous.right - 1f
            assertTrue(nextRow || sameRowAfter, "Facts must remain in reading order when wrapping")
        }
    }

    @Test
    fun fullBleedMovieKeepsFactsAndRatingBeforeSecondaryBadges() {
        show(movie.copy(genres = listOf("Science Fiction"), ageRating = "PG-13", status = "Released", language = "en"))
        val genre = compose.onNodeWithText("Science Fiction").assertIsDisplayed()
        val runtime = compose.onNodeWithText("1h 49m")
        val year = compose.onNodeWithText("2026")
        assertSameRow(genre, year)
        assertTrue(genre.fetchSemanticsNode().boundsInRoot.right <= runtime.fetchSemanticsNode().boundsInRoot.left)
        assertTrue(runtime.fetchSemanticsNode().boundsInRoot.right <= year.fetchSemanticsNode().boundsInRoot.left)
        // The rating is now part of the movie fact flow; a narrow measured
        // width may wrap it, but it never precedes the year or follows badges.
        val rating = compose.onNodeWithText("7.8").assertIsDisplayed()
        assertTrue(
            rating.centerY() > year.centerY() + 2f ||
                (abs(rating.centerY() - year.centerY()) < 2f &&
                    rating.fetchSemanticsNode().boundsInRoot.left >= year.fetchSemanticsNode().boundsInRoot.right),
        )
        assertBelow(compose.onNodeWithText("PG-13"), rating)
        assertSameRow(compose.onNodeWithText("PG-13"), compose.onNodeWithText("EN"))
    }

    private fun show(item: MetaPreview, showImdbRating: Boolean = true) {
        compose.setContent {
            MaterialTheme {
                HomeHeroMetaRows(
                    item = item,
                    isTablet = false,
                    showImdbRating = showImdbRating,
                    showMdbListRatings = false,
                )
            }
        }
    }

    private fun assertSameRow(first: SemanticsNodeInteraction, second: SemanticsNodeInteraction) {
        assertTrue(abs(first.centerY() - second.centerY()) < 2f)
    }

    private fun assertBelow(lower: SemanticsNodeInteraction, upper: SemanticsNodeInteraction) {
        assertTrue(lower.centerY() > upper.centerY() + 2f)
    }

    private fun SemanticsNodeInteraction.centerY(): Float =
        fetchSemanticsNode().boundsInRoot.center.y
}
