package com.nuvio.app.features.home.components

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.LocalPosterClickAnchor
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.ContinueWatchingSectionStyle
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeContinueWatchingAccessibilityTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()
    private val role = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val selectedProgress = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "42% watched")

    @After
    fun removeFixtureArt() {
        PosterZoomAnchorHolder.consume()
        files.forEach { it.delete() }
    }

    @Test
    fun cardStyleHasOneAccessibleTitleProgressAndOriginalAction() =
        assertProgressAndAction(ContinueWatchingSectionStyle.Card, localArtwork())

    @Test
    fun wideStyleHasOneAccessibleTitleProgressAndOriginalAction() =
        assertProgressAndAction(ContinueWatchingSectionStyle.Wide, localArtwork())

    @Test
    fun posterStyleHasOneAccessibleTitleProgressAndOriginalActionEvenWithoutArtwork() =
        assertProgressAndAction(ContinueWatchingSectionStyle.Poster, null)

    @Test
    fun posterNextUpUsesOnlyDisplayedEpisodeAndDoesNotInventProgress() {
        val item = fixture("next", null).copy(
            title = "Next saved episode",
            progressFraction = 0f,
            resumePositionMs = 0,
            isNextUp = true,
            episodeTitle = "Hidden spoiler in poster layout",
        )
        show(ContinueWatchingSectionStyle.Poster, mutableStateOf(listOf(item)), mutableStateOf(null), {})
        val action = role and hasClickAction() and titleMatcher(item.title)
        val node = compose.onNode(action).assertIsDisplayed()
        val config = node.fetchSemanticsNode().config
        val announced = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
        assertEquals(true, announced.contains("S1 E2"))
        assertEquals(false, config.contains(SemanticsProperties.StateDescription))
        assertEquals(1, compose.onAllNodes(titleMatcher(item.title)).fetchSemanticsNodes().size)
        compose.onNode(hasText("Hidden spoiler in poster layout") or hasContentDescription("Hidden spoiler in poster layout"))
            .assertDoesNotExist()
        compose.onNode(action and hasText("Next Up")).assertIsDisplayed()
    }

    @Test
    fun removedDisintegratingCardRetiresTheSemanticActionWithoutTouchingSurvivor() {
        val first = fixture("removed", null)
        val second = fixture("survives", null).copy(title = "Other saved title")
        val items = mutableStateOf(listOf(first, second))
        val request = mutableStateOf<DisintegrationRequest<String>?>(null)
        val opened = mutableListOf<String>()
        val longPressed = mutableListOf<String>()
        val clickAnchors = mutableListOf<PosterZoomAnchor>()
        val renderedActions = mutableMapOf<String, ContinueWatchingRenderedAction>()
        PosterZoomAnchorHolder.consume()
        show(
            ContinueWatchingSectionStyle.Poster, items, request,
            { opened.add(it.parentMetaId) },
            { longPressed.add(it.parentMetaId) },
            onClickAnchor = { clickAnchors.add(it) },
            onRenderedAction = { renderedActions[it.key] = it },
        )
        val originalAction = compose.onNode(role and hasClickAction() and titleMatcher(first.title)).assertIsDisplayed()
        val originalNode = originalAction.fetchSemanticsNode()
        // A Compose SemanticsActions wrapper may be rebound/detached as a lazy
        // slot is recycled. Capture the actual rendered app callbacks instead.
        val originalActionCallbacks = compose.runOnIdle { assertNotNull(renderedActions[first.parentMetaId]) }
        val survivingActionCallbacks = compose.runOnIdle { assertNotNull(renderedActions[second.parentMetaId]) }
        val staleClick = assertNotNull(originalActionCallbacks.click)
        val staleLongClick = assertNotNull(originalActionCallbacks.longClick)
        fun assertRetiredAppActions() {
            assertTrue(!originalActionCallbacks.canInvoke(false), "Removed action cannot publish click anchor")
            assertTrue(!originalActionCallbacks.canInvoke(true), "Removed action cannot publish long-click anchor")
            staleClick()
            staleLongClick()
            assertTrue(opened.isEmpty(), "Retired route invoked: $opened")
            assertTrue(longPressed.isEmpty(), "Retired long press invoked: $longPressed")
            assertTrue(clickAnchors.isEmpty())
            assertNull(PosterZoomAnchorHolder.consume())
        }

        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            request.value = DisintegrationRequest(1L, first.parentMetaId)
            assertRetiredAppActions() // Arm revokes the old action even before feed mutation.
            assertTrue(survivingActionCallbacks.canInvoke(false), "Unrelated item remains actionable on arm")
            items.value = listOf(second)
            assertRetiredAppActions() // Before any new frame or subcomposition.
            assertTrue(survivingActionCallbacks.canInvoke(false), "Unrelated item remains actionable")
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        // The previous accessibility service action may have been queued before the
        // removal. It must not open the removed route or publish a stale zoom anchor.
        compose.runOnIdle { assertRetiredAppActions() }
        compose.onNode(role and hasClickAction() and titleMatcher(first.title)).assertDoesNotExist()
        compose.onNode(titleMatcher(first.title)).assertDoesNotExist()
        assertTrue(compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().none { it.id == originalNode.id },
            "The retired card must not keep an anonymous merged click target")
        assertTrue(compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
            .fetchSemanticsNodes().none { it.id == originalNode.id },
            "The retired card must not keep an anonymous merged long-click target")
        compose.onNode(role and hasClickAction() and titleMatcher(second.title)).assertIsDisplayed()
        // The surviving item still has its exact route, even while the old card is being removed.
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()
        compose.onNode(role and hasClickAction() and titleMatcher(second.title)).performClick()
        compose.runOnIdle { assertEquals(listOf(second.parentMetaId), opened) }
    }

    @Test
    fun reappearedLogicalEpisodeMayRetainItsCachedPlayableIdentityButCloudFilesStayExact() {
        val item = fixture("alias", null).copy(videoId = "cached-playable-id")
        val raw = WatchProgressEntry(
            contentType = "series", parentMetaId = item.parentMetaId,
            parentMetaType = item.parentMetaType, videoId = "provider-playable-id",
            title = item.title, seasonNumber = item.seasonNumber, episodeNumber = item.episodeNumber,
            lastPositionMs = item.resumePositionMs, durationMs = item.durationMs, lastUpdatedEpochMs = 1L,
        )
        val armed = DisintegrationRequest(1L, item.parentMetaId)
        assertTrue(item.hasMatchingContinueWatchingProgress(raw))
        assertTrue(continueWatchingRemovalAllowsAction(armed, armed, item.parentMetaId) {
            item.hasMatchingContinueWatchingProgress(raw)
        })
        assertTrue(!item.hasMatchingContinueWatchingProgress(raw.copy(episodeNumber = 3)))
        assertTrue(!item.hasMatchingContinueWatchingProgress(raw.copy(parentMetaId = "other")))
        assertTrue(!item.hasMatchingContinueWatchingProgress(raw.copy(parentMetaType = "movie")))
        val movie = item.copy(parentMetaType = "movie", seasonNumber = null, episodeNumber = null)
        assertTrue(movie.hasMatchingContinueWatchingProgress(raw.copy(
            contentType = "movie", parentMetaType = "movie", seasonNumber = null, episodeNumber = null,
        )))
        val incomplete = item.copy(episodeNumber = null)
        assertTrue(!incomplete.hasMatchingContinueWatchingProgress(raw.copy(episodeNumber = null)))
        val cloud = item.copy(parentMetaType = CloudLibraryContentType)
        val cloudRaw = raw.copy(contentType = CloudLibraryContentType, parentMetaType = CloudLibraryContentType)
        assertTrue(!cloud.hasMatchingContinueWatchingProgress(cloudRaw))
        assertTrue(cloud.hasMatchingContinueWatchingProgress(cloudRaw.copy(videoId = cloud.videoId)))
        assertTrue(!item.hasMatchingContinueWatchingProgress(raw.copy(contentType = CloudLibraryContentType)))
        assertEquals("cached-playable-id", item.videoId)
    }

    private fun assertProgressAndAction(style: ContinueWatchingSectionStyle, artwork: String?) {
        val item = fixture("resume", artwork)
        val opened = mutableListOf<ContinueWatchingItem>()
        val longPressed = mutableListOf<ContinueWatchingItem>()
        val anchors = mutableListOf<PosterZoomAnchor?>()
        PosterZoomAnchorHolder.consume()
        show(style, mutableStateOf(listOf(item)), mutableStateOf(null), { opened.add(it) }, {
            longPressed.add(it)
            anchors.add(PosterZoomAnchorHolder.consume())
        })
        val action = role and hasClickAction() and titleMatcher(item.title)
        assertEquals(1, compose.onAllNodes(action).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodes(titleMatcher(item.title)).fetchSemanticsNodes().size)
        val node = compose.onNode(action and selectedProgress).assertIsDisplayed()
        val config = node.fetchSemanticsNode().config
        val announced = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ") +
            config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
        assertEquals(true, announced.contains("S1 E2"))
        assertEquals(1, Regex(Regex.escape(item.title)).findAll(announced).count(), "Title must be announced once")
        assertEquals(false, announced.contains("42% watched"), "Visible duplicate percent must not be announced twice")
        node.performClick()
        node.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.runOnIdle {
            assertEquals(listOf(item), opened)
            assertEquals(listOf(item), longPressed)
            if (style == ContinueWatchingSectionStyle.Wide) {
                assertNull(anchors.single()) // Wide intentionally has no poster-lift handoff.
            } else {
                val anchor = assertNotNull(anchors.single())
                assertTrue(anchor.boundsInRoot.width > 0 && anchor.boundsInRoot.height > 0)
                assertEquals(artwork, anchor.imageUrl)
            }
        }
    }

    private fun show(
        style: ContinueWatchingSectionStyle,
        items: androidx.compose.runtime.State<List<ContinueWatchingItem>>,
        request: androidx.compose.runtime.State<DisintegrationRequest<String>?>,
        onClick: (ContinueWatchingItem) -> Unit,
        onLongClick: ((ContinueWatchingItem) -> Unit)? = null,
        onClickAnchor: ((PosterZoomAnchor) -> Unit)? = null,
        onRenderedAction: ((ContinueWatchingRenderedAction) -> Unit)? = null,
    ) {
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalPosterClickAnchor provides onClickAnchor) {
                    Box(Modifier.width(390.dp)) {
                        val renderedRequest = request.value
                        HomeContinueWatchingSection(
                            items = items.value,
                            style = style,
                            dataSourceKey = WatchProgressSource.NUVIO_SYNC,
                            onItemClick = onClick,
                            onItemLongPress = onLongClick,
                            disintegrationRequest = request.value,
                            isItemActionCurrent = { item ->
                                continueWatchingRemovalAllowsAction(renderedRequest, request.value, item.parentMetaId) {
                                    items.value.any { it === item }
                                } && items.value.any { it === item }
                            },
                            onRenderedAction = onRenderedAction,
                        )
                    }
                }
            }
        }
    }

    private fun titleMatcher(title: String) = hasText(title) or hasContentDescription(title, substring = true)

    private fun fixture(id: String, artwork: String?) = ContinueWatchingItem(
        parentMetaId = id,
        parentMetaType = "series",
        videoId = "$id:1:2",
        title = "Evening saved title",
        subtitle = "",
        imageUrl = artwork,
        poster = artwork,
        background = artwork,
        seasonNumber = 1,
        episodeNumber = 2,
        episodeTitle = "Episode fixture",
        resumePositionMs = 252_000,
        durationMs = 600_000,
        progressFraction = 0.42f,
    )

    private fun localArtwork(): String {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF305070.toInt())
        try {
            val file = File.createTempFile("cw-accessibility-", ".png", RuntimeEnvironment.getApplication().cacheDir)
            files += file
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return Uri.fromFile(file).toString()
        } finally { bitmap.recycle() }
    }
}
