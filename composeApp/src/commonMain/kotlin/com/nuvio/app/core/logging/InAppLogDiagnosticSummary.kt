package com.nuvio.app.core.logging

/** Known diagnostic categories only. Unknown tags never become summary data. */
internal enum class InAppDiagnosticCategory {
    Player, Streams, Addon, Plugin, Metadata, Network, App, Other,
}

internal data class InAppLogDiagnosticSummary(
    val retainedCount: Int,
    val retainedLimit: Int,
    val levelCounts: Map<InAppLogLevel, Int>,
    val categoryCounts: Map<InAppDiagnosticCategory, Int>,
    val startup: StartupLogDiagnosticFacts = StartupLogDiagnosticFacts(),
)

/** Called by an explicitly opened diagnostics panel, never by log producers.
 * One immutable snapshot, no messages, raw tags, paths, URLs or content IDs.
 */
internal fun summarizeInAppLogs(entries: List<InAppLogEntry>, limit: Int): InAppLogDiagnosticSummary {
    val levels = IntArray(InAppLogLevel.entries.size)
    val categories = IntArray(InAppDiagnosticCategory.entries.size)
    val startup = StartupLogDiagnosticAccumulator()
    for (entry in entries) {
        startup.accept(entry)
        levels[entry.level.ordinal]++
        val category = when (entry.category) {
            "Player" -> InAppDiagnosticCategory.Player
            "Streams" -> InAppDiagnosticCategory.Streams
            "Addon" -> InAppDiagnosticCategory.Addon
            "Plugin" -> InAppDiagnosticCategory.Plugin
            "Metadata" -> InAppDiagnosticCategory.Metadata
            "Network" -> InAppDiagnosticCategory.Network
            "App" -> InAppDiagnosticCategory.App
            else -> InAppDiagnosticCategory.Other
        }
        categories[category.ordinal]++
    }
    return InAppLogDiagnosticSummary(
        retainedCount = entries.size,
        retainedLimit = limit,
        levelCounts = InAppLogLevel.entries.associateWith { levels[it.ordinal] },
        categoryCounts = InAppDiagnosticCategory.entries.associateWith { categories[it.ordinal] },
        startup = startup.snapshot(),
    )
}
