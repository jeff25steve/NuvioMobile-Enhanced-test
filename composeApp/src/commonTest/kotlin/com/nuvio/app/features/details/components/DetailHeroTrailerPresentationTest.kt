package com.nuvio.app.features.details.components

import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DetailHeroTrailerPresentationTest {
    @Test
    fun replacingResolvedSourceWithIdenticalUrlsRejectsOldOutputEvents() {
        val source = TrailerPlaybackSource("https://example.invalid/video", "https://example.invalid/audio")
        val previous = DetailHeroTrailerPresentation(source)
        val current = DetailHeroTrailerPresentation(source.copy())
        val oldMount = DetailHeroTrailerMount(previous)
        val newMount = DetailHeroTrailerMount(current)
        var ready = false
        assertTrue(oldMount.publishReady(oldMount, previous, true) { ready = it })
        assertTrue(ready)
        ready = false // A replacement mount starts covered.
        assertFalse(oldMount.publishReady(newMount, current, true) { ready = it })
        assertFalse(ready)
        assertTrue(newMount.publishReady(newMount, current, true) { ready = it })
        assertTrue(ready)
        assertFalse(oldMount.publishReady(newMount, current, false) { ready = it })
        assertTrue(ready)
        assertTrue(newMount.publishReady(newMount, current, false) { ready = it })
        assertFalse(ready)
        assertTrue(newMount.publishReady(newMount, current, true) { ready = it })
        assertFalse(newMount.publishReady(null, current, false) { ready = it })
        assertTrue(ready)
    }

    @Test
    fun transferringSameResolvedTrailerBetweenLayoutsRejectsOldMountCallbacks() {
        val source = TrailerPlaybackSource("https://example.invalid/video", null)
        val presentation = DetailHeroTrailerPresentation(source)
        val phone = DetailHeroTrailerMount(presentation)
        val tablet = DetailHeroTrailerMount(presentation)
        var ready = false
        assertTrue(phone.publishReady(phone, presentation, true) { ready = it })
        assertTrue(ready)
        ready = false
        assertFalse(phone.publishReady(tablet, presentation, true) { ready = it })
        assertFalse(ready)
        assertTrue(tablet.publishReady(tablet, presentation, true) { ready = it })
        assertFalse(phone.publishReady(tablet, presentation, false) { ready = it })
        assertTrue(ready)
        // Mini player removes the mount even though the resolved URL is retained.
        assertFalse(tablet.publishReady(null, presentation, false) { ready = it })
        assertTrue(ready)
    }

    @Test
    fun muteControlRequiresCurrentOutputAndRouteWithoutMiniPlayer() {
        assertTrue(detailHeroTrailerControlsReady(true, true, true, false))
        assertFalse(detailHeroTrailerControlsReady(false, true, true, false))
        assertFalse(detailHeroTrailerControlsReady(true, false, true, false))
        assertFalse(detailHeroTrailerControlsReady(true, true, false, false))
        assertFalse(detailHeroTrailerControlsReady(true, true, true, true))
    }
}
