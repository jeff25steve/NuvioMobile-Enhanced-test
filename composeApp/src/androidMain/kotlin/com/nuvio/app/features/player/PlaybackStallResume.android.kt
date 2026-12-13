package com.nuvio.app.features.player

import androidx.media3.common.PlaybackException
import java.io.EOFException
import java.util.Collections
import java.util.IdentityHashMap

internal fun PlaybackException.toPlaybackSourceFailure(): PlaybackSourceFailure {
    if (errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) {
        return PlaybackSourceFailure.ReadPositionOutOfRange
    }
    val closed = errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        hasCauseOfType(this, EOFException::class.java)
    return if (closed) PlaybackSourceFailure.ClosedStream else PlaybackSourceFailure.None
}

/**
 * Walks a platform exception chain without assuming that every Throwable cause graph is acyclic.
 * Identity tracking matters here: Throwable equality is not a suitable way to detect repeated nodes.
 */
internal fun hasCauseOfType(
    error: Throwable,
    causeType: Class<out Throwable>,
): Boolean {
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = error
    while (current != null && visited.add(current)) {
        if (causeType.isInstance(current)) return true
        current = current.cause
    }
    return false
}
