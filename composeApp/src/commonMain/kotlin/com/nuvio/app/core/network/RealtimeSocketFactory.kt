package com.nuvio.app.core.network

import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.realtime.RealtimeMessage
import io.github.jan.supabase.realtime.RealtimeProtocolVersion
import io.github.jan.supabase.realtime.websocket.RealtimeWebsocket
import io.github.jan.supabase.realtime.websocket.RealtimeWebsocketFactory
import io.ktor.websocket.Frame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.Volatile

@OptIn(SupabaseInternal::class)
internal class RealtimeSocketFactory(
    private val connect: suspend (String) -> RealtimeWebsocket,
) : RealtimeWebsocketFactory {
    @Volatile
    private var unansweredHeartbeat: String? = null

    // Supabase 3.9 defaults to V2. Remember the last negotiated version across reconnects.
    @Volatile
    private var protocolVersion: RealtimeProtocolVersion = RealtimeProtocolVersion.V2

    override suspend fun create(url: String): RealtimeWebsocket {
        val socket = Socket(connect(url))
        unansweredHeartbeat?.let { ref ->
            socket.send(
                RealtimeMessage(PHOENIX, HEARTBEAT, JsonObject(emptyMap()), ref),
                protocolVersion,
            )
        }
        return socket
    }

    private inner class Socket(private val socket: RealtimeWebsocket) : RealtimeWebsocket by socket {
        override suspend fun send(message: RealtimeMessage, vsn: RealtimeProtocolVersion) {
            protocolVersion = vsn
            if (message.topic == PHOENIX && message.event == HEARTBEAT) {
                unansweredHeartbeat = message.ref
            }
            socket.send(message, vsn)
        }

        override suspend fun receive(): Frame {
            val frame = socket.receive()
            val message = frame.decodeRealtimeMessage(protocolVersion)
            if (message?.topic == PHOENIX && message.ref == unansweredHeartbeat) {
                unansweredHeartbeat = null
            }
            return frame
        }
    }

    private companion object {
        const val PHOENIX = "phoenix"
        const val HEARTBEAT = "heartbeat"
        val realtimeJson = Json { ignoreUnknownKeys = true }
    }
}

private fun Frame.decodeRealtimeMessage(vsn: RealtimeProtocolVersion): RealtimeMessage? {
    val text = (this as? Frame.Text)?.data?.decodeToString() ?: return null
    return runCatching {
        when (vsn) {
            RealtimeProtocolVersion.V1 -> RealtimeSocketFactoryJson.decodeFromString<RealtimeMessage>(text)
            RealtimeProtocolVersion.V2 -> {
                val array = RealtimeSocketFactoryJson.decodeFromString<JsonArray>(text)
                if (array.size < 5) {
                    null
                } else {
                    RealtimeMessage(
                        topic = array[2].jsonPrimitive.content,
                        event = array[3].jsonPrimitive.content,
                        payload = array[4].jsonObject,
                        ref = array[1].jsonPrimitive.contentOrNull,
                        joinRef = array[0].jsonPrimitive.contentOrNull,
                    )
                }
            }
        }
    }.getOrNull()
}

private val RealtimeSocketFactoryJson = Json { ignoreUnknownKeys = true }
