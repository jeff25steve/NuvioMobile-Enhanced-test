package com.nuvio.app.features.player.aiostreams

import com.nuvio.app.features.player.PlayerRemoteSubtitleTransport
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * One selection ticket per native ASS renderer. A reset, clear, release or newer
 * selection permanently retires the previous ticket, including queued worker work.
 */
internal class NativeAssExternalGeneration {
    private val current = AtomicReference<Any?>(null)

    fun begin(): Any = Any().also(current::set)

    fun invalidate() { current.set(null) }

    fun isCurrent(ticket: Any): Boolean = current.get() === ticket

    /** Same exact admission is used by the coroutine and native worker queue. */
    fun admission(ticket: Any, job: Job?, owner: () -> Boolean): () -> Boolean = {
        job?.isCancelled != true && isCurrent(ticket) && owner()
    }
}

/** Prepare bytes only after the actual source-scoped transport and selection are current. */
internal suspend fun prepareNativeExternalAssScript(
    url: String,
    headers: Map<String, String>,
    admit: () -> Boolean,
    readText: suspend (String, Map<String, String>, () -> Boolean) -> String =
        PlayerRemoteSubtitleTransport::readText,
): ByteArray? {
    currentCoroutineContext().ensureActive()
    if (!admit()) return null
    val body = readText(url, headers, admit)
    currentCoroutineContext().ensureActive()
    if (!admit()) return null
    val text = body.trimStart('\uFEFF', ' ', '\r', '\n')
    if (!text.startsWith("[Script Info]", ignoreCase = true)) return null
    // The existing reader bounds decoded response bytes; transcoding to UTF-8
    // preserves the script's existing renderer-facing representation.
    val bytes = text.toByteArray(Charsets.UTF_8)
    currentCoroutineContext().ensureActive()
    return bytes.takeIf { admit() }
}
