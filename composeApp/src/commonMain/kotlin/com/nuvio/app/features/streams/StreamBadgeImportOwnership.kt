package com.nuvio.app.features.streams

import com.nuvio.app.core.i18n.localizedBadgeImportFailed
import com.nuvio.app.core.i18n.localizedBadgeImportLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Read and publish against the originally admitted local owner. Fetch and parse outside
 * the ownership gate, then merge into the latest rules and recheck the import limit.
 */
internal suspend fun importOwnedStreamBadgeRules(
    normalizedUrl: String,
    runIfCurrent: (() -> Unit) -> Boolean,
    readRules: () -> StreamBadgeRules,
    fetch: suspend (String) -> String,
    commit: (StreamBadgeRules) -> Unit,
): StreamBadgeImportResult {
    val context = currentCoroutineContext()
    fun <T> current(action: () -> T): T {
        var result: Result<T>? = null
        if (!runIfCurrent {
                context.ensureActive()
                result = Result.success(action())
            }) throw CancellationException("Badge import owner changed")
        return checkNotNull(result).getOrThrow()
    }

    fun StreamBadgeRules.hasCapacity(): Boolean =
        imports.any { it.sourceUrl.equals(normalizedUrl, ignoreCase = true) } ||
            imports.size < STREAM_BADGE_IMPORT_LIMIT

    fun capacityError(): StreamBadgeImportResult.Error {
        val error = StreamBadgeImportResult.Error(localizedBadgeImportLimit(STREAM_BADGE_IMPORT_LIMIT))
        return current { error }
    }

    return try {
        context.ensureActive()
        if (!current { readRules().normalized().hasCapacity() }) return capacityError()
        val payload = fetch(normalizedUrl)
        context.ensureActive()
        val parsedImport = StreamBadgeRulesParser.parse(normalizedUrl, payload)
        context.ensureActive()
        val published = current {
            val latestRules = readRules().normalized()
            if (!latestRules.hasCapacity()) {
                null
            } else {
                val nextRules = latestRules.upsert(parsedImport, activate = true)
                commit(nextRules)
                nextRules
            }
        }
        if (published != null) StreamBadgeImportResult.Success(published) else capacityError()
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        context.ensureActive()
        val result = StreamBadgeImportResult.Error(error.message ?: localizedBadgeImportFailed())
        current { result }
    }
}
