package com.nuvio.app.features.player

import java.io.OutputStream

/**
 * Production binding for whole-body subtitle consumers. The same isolated HTTP
 * client applies the direct Media3 route's origin and User-Agent policy.
 * Call sites must supply the current source/session admission check.
 */
internal object PlayerRemoteSubtitleTransport {
    private val reader by lazy {
        RemoteSubtitleReader(newCall = PlayerPlaybackNetworking::createSubtitleHttpCall)
    }

    suspend fun readText(
        url: String,
        headers: Map<String, String>,
        admit: () -> Boolean,
    ): String = reader.readText(url, headers, admit)

    suspend fun copyFile(
        url: String,
        headers: Map<String, String>,
        output: OutputStream,
        maxBytes: Long,
        admit: () -> Boolean,
    ): Long = reader.copyFile(url, headers, output, maxBytes, admit)
}
