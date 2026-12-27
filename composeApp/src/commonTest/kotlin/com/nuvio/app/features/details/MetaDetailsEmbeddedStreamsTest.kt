package com.nuvio.app.features.details

import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MetaDetailsEmbeddedStreamsTest {
    @Test
    fun `root lookup flattens episode streams in video order`() {
        val first = stream("first")
        val second = stream("second")
        val third = stream("third")
        val fourth = stream("fourth")
        val meta = MetaDetails(
            id = "show",
            type = "series",
            name = "Show",
            videos = listOf(
                MetaVideo(id = "show:1:1", title = "Episode 1", streams = listOf(first, second)),
                MetaVideo(id = "show:1:2", title = "Episode 2", streams = listOf(third)),
                MetaVideo(id = "show:1:3", title = "Episode 3", streams = listOf(fourth)),
            ),
        )

        assertEquals(listOf(first, second, third, fourth), findEmbeddedStreamsForMeta(meta, "show"))
    }

    @Test
    fun `exact episode lookup keeps its direct stream list`() {
        val first = stream("first")
        val second = stream("second")
        val meta = MetaDetails(
            id = "show",
            type = "series",
            name = "Show",
            videos = listOf(
                MetaVideo(id = "show:1:1", title = "Episode 1", streams = listOf(first)),
                MetaVideo(id = "show:1:2", title = "Episode 2", streams = listOf(second)),
            ),
        )

        assertSame(meta.videos[1].streams, findEmbeddedStreamsForMeta(meta, "show:1:2"))
    }

    @Test
    fun `same title stream lookup fails closed during transition and old owner cannot return after ABA`() {
        var revision = 1L
        var ready = true
        fun owner(expected: Long = revision) = MetadataAccessOwner(expected) { action ->
            if (!ready || revision != expected) false else {
                action()
                true
            }
        }
        val slot = MetadataOwnerSlot()
        val a = owner()
        val first = stream("owner A")
        val second = stream("owner B")
        var state: MetaDetails? = MetaDetails(
            id = "show", type = "series", name = "Show",
            videos = listOf(MetaVideo(id = "show:1:1", title = "Episode", streams = listOf(first))),
        )
        slot.admit(a) {}
        assertEquals(listOf(first), slot.readEmbeddedStreams("show:1:1") { state })

        // Revocation is synchronous even if detached visible UI has not reset yet.
        ready = false
        revision++
        assertTrue(slot.readEmbeddedStreams("show:1:1") { state }.isEmpty())
        ready = true
        val b = owner()
        slot.admit(b) { state = null }
        assertTrue(slot.readEmbeddedStreams("show:1:1") { state }.isEmpty())
        slot.read(b) {
            state = MetaDetails(
                id = "show", type = "series", name = "Show",
                videos = listOf(MetaVideo(id = "show:1:1", title = "Episode", streams = listOf(second))),
            )
        }
        slot.read(a) { state = null }
        assertEquals(listOf(second), slot.readEmbeddedStreams("show:1:1") { state })

        revision++
        val aAgain = owner()
        slot.admit(aAgain) { state = null }
        slot.read(a) { state = MetaDetails(id = "show", type = "movie", name = "Late A") }
        assertTrue(slot.readEmbeddedStreams("show:1:1") { state }.isEmpty())
    }

    private fun stream(name: String) = StreamItem(name = name, addonName = "addon", addonId = "addon")
}
