package com.nuvio.app.core.logging

internal const val STARTUP_DIAGNOSTIC_LOG_TAG = "App/StartupPreload"
private const val MAX_STARTUP_DIAGNOSTIC_MS = 86_400_000L
private const val CRITICAL_PREFIX = "critical preload completed in "
private const val POST_FRAME_PREFIX = "post-frame warmup completed in "
private const val SLOW_CRITICAL_MESSAGE = "critical preload slower than 6000ms, still waiting"

internal enum class StartupWarmupOperation(val logLabel: String) {
    DownloadsTransferStore("downloadsTransferStore"),
    DownloadsRepository("downloadsRepository"),
    LiveTv("liveTv"),
    PlayerSettings("playerSettings"),
    P2pSettings("p2pSettings"),
    Servers("servers"),
    MetaScreen("metaScreen"),
    Library("library"),
    ;

    internal val messagePrefix = "warmup $logLabel finished in "
}

/** Existing retained startup measurements only. Missing/evicted facts remain unavailable.
 * Warmup durations describe termination, not a claim that the operation succeeded.
 */
internal data class StartupLogDiagnosticFacts(
    val criticalPreloadMs: Long? = null,
    val postFrameWarmupMs: Long? = null,
    val recordedSlowCriticalWarning: Boolean = false,
    val warmupDurationMs: Map<StartupWarmupOperation, Long> = emptyMap(),
)

/** Created only by the explicit diagnostic summary, not by application startup. */
internal class StartupLogDiagnosticAccumulator {
    private var critical: Long? = null
    private var postFrame: Long? = null
    private var slowCritical = false
    private val warmups = linkedMapOf<StartupWarmupOperation, Long>()

    fun accept(entry: InAppLogEntry) {
        if (entry.tag != STARTUP_DIAGNOSTIC_LOG_TAG) return
        val message = entry.message
        if (entry.level == InAppLogLevel.Warn && message == SLOW_CRITICAL_MESSAGE) {
            slowCritical = true
            return
        }
        if (entry.level != InAppLogLevel.Info) return
        when {
            message.startsWith(CRITICAL_PREFIX) -> duration(message, CRITICAL_PREFIX)?.let { critical = it }
            message.startsWith(POST_FRAME_PREFIX) -> duration(message, POST_FRAME_PREFIX)?.let { postFrame = it }
            message.startsWith("warmup ") -> {
                val operation = StartupWarmupOperation.entries.firstOrNull { message.startsWith(it.messagePrefix) }
                    ?: return
                duration(message, operation.messagePrefix)?.let { warmups[operation] = it }
            }
        }
    }

    fun snapshot() = StartupLogDiagnosticFacts(critical, postFrame, slowCritical, warmups.toMap())

    private fun duration(message: String, prefix: String): Long? {
        if (!message.startsWith(prefix) || !message.endsWith("ms")) return null
        val end = message.length - 2
        if (end - prefix.length !in 1..8) return null
        var value = 0L
        for (index in prefix.length until end) {
            val digit = message[index]
            if (digit !in '0'..'9') return null
            value = value * 10L + (digit - '0')
        }
        return value.takeIf { it <= MAX_STARTUP_DIAGNOSTIC_MS }
    }
}
