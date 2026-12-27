package com.nuvio.app.features.player

/** Main-thread-owned load identity. URLs and other media data are not ownership tokens. */
internal class CastLoadAttemptGate<S : Any, C : Any> {
    internal class Attempt<S : Any, C : Any>(val session: S, val client: C)

    private var current: Attempt<S, C>? = null

    fun begin(session: S, client: C): Attempt<S, C> =
        Attempt(session, client).also { current = it }

    fun clear() {
        current = null
    }

    fun runIfCurrent(
        attempt: Attempt<S, C>,
        session: S?,
        client: C?,
        frameworkSession: S?,
        frameworkClient: C?,
        action: () -> Unit,
    ): Boolean {
        if (current !== attempt ||
            attempt.session !== session ||
            attempt.client !== client ||
            attempt.session !== frameworkSession ||
            attempt.client !== frameworkClient
        ) return false
        action()
        return true
    }
}
