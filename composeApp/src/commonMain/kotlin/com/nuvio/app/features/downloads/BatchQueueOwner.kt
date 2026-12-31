package com.nuvio.app.features.downloads

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A resolved source is actionable only for the exact owner that started the lookup. */
internal suspend fun <T : Any> resolveOwnedBatchSource(
    isCurrent: () -> Boolean,
    resolve: suspend () -> T,
): T? {
    currentCoroutineContext().ensureActive()
    if (!isCurrent()) return null
    val resolved = resolve()
    currentCoroutineContext().ensureActive()
    return resolved.takeIf { isCurrent() }
}
