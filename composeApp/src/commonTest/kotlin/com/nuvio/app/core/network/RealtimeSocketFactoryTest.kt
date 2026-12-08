package com.nuvio.app.core.network

import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.realtime.RealtimeMessage
import io.github.jan.supabase.realtime.RealtimeProtocolVersion
import io.github.jan.supabase.realtime.websocket.RealtimeWebsocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(SupabaseInternal::class)
class RealtimeSocketFactoryTest {

    @Test
    fun unansweredV2HeartbeatIsRetriedOnReconnectWithTheSameRef() = runTest {
        val first = FakeRealtimeWebsocket()
        val second = FakeRealtimeWebsocket()
        var nextSocket = 0
        val factory = RealtimeSocketFactory {
            if (nextSocket++ == 0) first else second
        }

        factory.create(URL).send(heartbeat("v2-ref"), RealtimeProtocolVersion.V2)
        factory.create(URL)

        assertEquals("v2-ref", second.sentMessages.single().ref)
        assertEquals(RealtimeProtocolVersion.V2, second.sentVersions.single())
    }

    @Test
    fun v2HeartbeatReplyClearsRetryBeforeReconnect() = runTest {
        val first = FakeRealtimeWebsocket().apply {
            incomingFrame = Frame.Text(
                true,
                """[null,"v2-ref","phoenix","phx_reply",{"status":"ok","response":{}}]""".encodeToByteArray(),
            )
        }
        val second = FakeRealtimeWebsocket()
        var nextSocket = 0
        val factory = RealtimeSocketFactory {
            if (nextSocket++ == 0) first else second
        }

        val socket = factory.create(URL)
        socket.send(heartbeat("v2-ref"), RealtimeProtocolVersion.V2)
        socket.receive()
        factory.create(URL)

        assertTrue(second.sentMessages.isEmpty())
    }

    @Test
    fun v1HeartbeatReplyClearsRetryBeforeReconnect() = runTest {
        val first = FakeRealtimeWebsocket().apply {
            incomingFrame = Frame.Text(
                true,
                """{"topic":"phoenix","event":"phx_reply","payload":{"status":"ok"},"ref":"v1-ref","join_ref":null}""".encodeToByteArray(),
            )
        }
        val second = FakeRealtimeWebsocket()
        var nextSocket = 0
        val factory = RealtimeSocketFactory {
            if (nextSocket++ == 0) first else second
        }

        val socket = factory.create(URL)
        socket.send(heartbeat("v1-ref"), RealtimeProtocolVersion.V1)
        socket.receive()
        factory.create(URL)

        assertTrue(second.sentMessages.isEmpty())
    }

    private fun heartbeat(ref: String) =
        RealtimeMessage("phoenix", "heartbeat", JsonObject(emptyMap()), ref)

    private class FakeRealtimeWebsocket : RealtimeWebsocket {
        override val hasIncomingMessages: Boolean = true
        var incomingFrame: Frame = Frame.Text(true, "{}".encodeToByteArray())
        val sentMessages = mutableListOf<RealtimeMessage>()
        val sentVersions = mutableListOf<RealtimeProtocolVersion>()

        override fun makeRef(): String = "fake-ref"

        override suspend fun send(message: RealtimeMessage, vsn: RealtimeProtocolVersion) {
            sentMessages += message
            sentVersions += vsn
        }

        override suspend fun send(data: ByteArray) = Unit

        override suspend fun receive(): Frame = incomingFrame

        override suspend fun blockUntilDisconnect() = Unit

        override fun disconnect() = Unit
    }

    private companion object {
        const val URL = "wss://realtime.example.test/socket"
    }
}
