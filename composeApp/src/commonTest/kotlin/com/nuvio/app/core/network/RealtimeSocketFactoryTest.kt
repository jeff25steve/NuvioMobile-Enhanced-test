package com.nuvio.app.core.network

import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.realtime.RealtimeMessage
import io.github.jan.supabase.realtime.RealtimeProtocolVersion
import io.github.jan.supabase.realtime.websocket.RealtimeWebsocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(SupabaseInternal::class)
class RealtimeSocketFactoryTest {
    private class FakeSocket : RealtimeWebsocket {
        val sent = mutableListOf<Pair<RealtimeMessage, RealtimeProtocolVersion>>()
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        override val hasIncomingMessages = true
        override suspend fun receive(): Frame = incoming.receive()
        override suspend fun send(message: RealtimeMessage, vsn: RealtimeProtocolVersion) {
            sent += message to vsn
        }
        override suspend fun send(data: ByteArray) = Unit
        override fun makeRef(): String = "fake-ref"
        override suspend fun blockUntilDisconnect() = Unit
        override fun disconnect() = Unit
    }

    private fun heartbeat(ref: String) = RealtimeMessage("phoenix", "heartbeat", JsonObject(emptyMap()), ref)

    private fun replyFrame(ref: String, vsn: RealtimeProtocolVersion) = when (vsn) {
        RealtimeProtocolVersion.V1 -> Frame.Text(
            true,
            """{"topic":"phoenix","event":"phx_reply","payload":{},"ref":"$ref","join_ref":null}""".encodeToByteArray(),
        )
        RealtimeProtocolVersion.V2 -> Frame.Text(
            true,
            """[null,"$ref","phoenix","phx_reply",{}]""".encodeToByteArray(),
        )
    }

    @Test
    fun replaysUnansweredV2HeartbeatWithTheNegotiatedProtocolAfterReconnect() = runTest {
        val sockets = mutableListOf<FakeSocket>()
        val factory = RealtimeSocketFactory { FakeSocket().also(sockets::add) }

        factory.create("wss://test").send(heartbeat("7"), RealtimeProtocolVersion.V2)
        factory.create("wss://test")

        assertEquals(heartbeat("7") to RealtimeProtocolVersion.V2, sockets[1].sent.single())
    }

    @Test
    fun skipsV2HeartbeatReplayAfterItsReply() = runTest {
        val sockets = mutableListOf<FakeSocket>()
        val factory = RealtimeSocketFactory { FakeSocket().also(sockets::add) }

        val first = factory.create("wss://test")
        first.send(heartbeat("7"), RealtimeProtocolVersion.V2)
        sockets[0].incoming.send(replyFrame("7", RealtimeProtocolVersion.V2))
        first.receive()
        factory.create("wss://test")

        assertTrue(sockets[1].sent.isEmpty())
    }

    @Test
    fun skipsV1HeartbeatReplayAfterItsReply() = runTest {
        val sockets = mutableListOf<FakeSocket>()
        val factory = RealtimeSocketFactory { FakeSocket().also(sockets::add) }

        val first = factory.create("wss://test")
        first.send(heartbeat("8"), RealtimeProtocolVersion.V1)
        sockets[0].incoming.send(replyFrame("8", RealtimeProtocolVersion.V1))
        first.receive()
        factory.create("wss://test")

        assertTrue(sockets[1].sent.isEmpty())
    }
}
