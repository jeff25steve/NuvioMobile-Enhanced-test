package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.usenet.UsenetFallbackSession
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsenetPlaybackFallbackPolicyTest {
    private fun stream(id: String) = StreamItem(
        name = id,
        nzbUrl = "https://indexer.example/$id.nzb",
        addonName = "Usenet",
        addonId = "usenet:test",
    )

    @Test
    fun onlyAFailedSessionOwningTheActiveEngineUrlCanAdvance() {
        val selected = stream("selected")
        val session = UsenetFallbackSession(
            selected = selected,
            orderedStreams = listOf(selected, stream("next")),
            isEnabled = { true },
        )
        val engineUrl = "http://127.0.0.1:1234/stream/session-a/movie.mkv"
        session.resolved(selected.copy(url = engineUrl, nzbServers = emptyList()))

        assertFalse(
            shouldStartUsenetReleaseFallback(
                failedUrl = engineUrl,
                session = session,
                playbackFailedForGood = false,
            ),
        )
        assertFalse(
            shouldStartUsenetReleaseFallback(
                failedUrl = "http://127.0.0.1:1234/stream/session-b/movie.mkv",
                session = session,
                playbackFailedForGood = true,
            ),
        )
        assertTrue(
            shouldStartUsenetReleaseFallback(
                failedUrl = engineUrl,
                session = session,
                playbackFailedForGood = true,
            ),
        )
    }

    @Test
    fun anExhaustedOrDisabledSessionCannotAdvance() {
        val selected = stream("selected")
        val disabled = UsenetFallbackSession(
            selected = selected,
            orderedStreams = listOf(selected, stream("next")),
        )
        val engineUrl = "http://127.0.0.1:1234/stream/session-a/movie.mkv"
        disabled.resolved(selected.copy(url = engineUrl, nzbServers = emptyList()))

        assertFalse(
            shouldStartUsenetReleaseFallback(
                failedUrl = engineUrl,
                session = disabled,
                playbackFailedForGood = true,
            ),
        )
    }
}
