package com.nuvio.app.features.player

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class PlayerLiveChannelPreparationTest {
    private val channel = LiveTvChannel(
        id = "channel-1",
        name = "News",
        streamUrl = "https://example.com/live.m3u8",
    )

    @Test
    fun `uses prepared channel when preparation succeeds`() = runTest {
        val prepared = channel.copy(streamUrl = "https://cdn.example.com/live.m3u8")

        assertEquals(prepared, prepareLiveChannelForPlayer(channel) { prepared })
    }

    @Test
    fun `falls back to original channel when optional preparation fails`() = runTest {
        assertEquals(channel, prepareLiveChannelForPlayer(channel) {
            throw IllegalStateException("metadata unavailable")
        })
    }

    @Test
    fun `propagates cancellation instead of switching to the original channel`() = runTest {
        val cancellation = CancellationException("player screen disposed")
        val thrown = assertFailsWith<CancellationException> {
            prepareLiveChannelForPlayer(channel) { throw cancellation }
        }
        assertSame(cancellation, thrown)
    }
}
