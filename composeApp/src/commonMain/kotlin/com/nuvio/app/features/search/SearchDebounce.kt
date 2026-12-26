package com.nuvio.app.features.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A recent selection can arrive before composition, an IME submission during the wait.
 * Both release the same screen-owned search instead of launching a second request.
 */
internal class SearchDebounce {
    private val submission = MutableStateFlow<String?>(null)

    fun edited() {
        submission.value = null
    }

    fun submit(query: String) {
        submission.value = query.trim().takeIf { it.isNotEmpty() }
    }

    suspend fun awaitQuery(normalizedQuery: String) {
        withTimeoutOrNull(350L) { submission.first { it == normalizedQuery } }
        submission.compareAndSet(normalizedQuery, null)
    }
}
