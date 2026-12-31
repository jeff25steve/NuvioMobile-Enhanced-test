package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.logging.InAppDiagnosticCategory
import com.nuvio.app.core.logging.InAppLogDiagnosticSummary
import com.nuvio.app.core.logging.InAppLogLevel
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.StartupWarmupOperation
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Exact app-owned actions for one rendered closed row or open dialog. */
internal class DebugDiagnosticsActions(
    private val session: DebugDiagnosticsSession,
    private val token: Any,
    private val active: State<Boolean>,
) {
    val enabled: Boolean get() = active.value
    val snapshot: InAppLogDiagnosticSummary? get() = session.snapshot

    fun open() { if (enabled) session.open(token) }
    fun refresh() { if (enabled) session.refresh(token) }
    fun close() { if (enabled) session.close(token) }
}

@Composable
internal fun rememberDebugDiagnosticsActions(readSnapshot: () -> InAppLogDiagnosticSummary): DebugDiagnosticsActions {
    val latestReader = rememberUpdatedState(readSnapshot)
    val active = LocalScreenActive.current
    val currentActive = rememberUpdatedState(active)
    // An observed activity transition retires even an unopened row's actions.
    val session = remember(active) { DebugDiagnosticsSession { latestReader.value() } }
    DisposableEffect(session) { onDispose { session.retire() } }
    val renderedActionToken = session.actionToken
    return remember(session, renderedActionToken) {
        DebugDiagnosticsActions(session, renderedActionToken, currentActive)
    }
}

/** The only presentation entry point, nested in existing Advanced > Debugging. */
@Composable
internal fun DebugDiagnosticsEntry(
    isTablet: Boolean,
    readSnapshot: () -> InAppLogDiagnosticSummary = { InAppLogger.diagnosticSummary() },
) {
    DebugDiagnosticsEntry(isTablet, rememberDebugDiagnosticsActions(readSnapshot))
}

@Composable
internal fun DebugDiagnosticsEntry(isTablet: Boolean, actions: DebugDiagnosticsActions) {
    // Retire clickable/dialog nodes along with their admission identity. Reused
    // semantics nodes can forward to the latest onClick rather than capture it.
    key(actions) {
        SettingsNavigationRow(
            title = stringResource(Res.string.debug_diagnostics_title),
            description = stringResource(Res.string.debug_diagnostics_description),
            isTablet = isTablet,
            enabled = actions.enabled,
            onClick = actions::open,
        )
        actions.snapshot?.takeIf { actions.enabled }?.let { snapshot ->
            DebugDiagnosticsDialog(
                snapshot = snapshot,
                onRefresh = actions::refresh,
                onDismiss = actions::close,
            )
        }
    }
}

@Composable
private fun DebugDiagnosticsDialog(
    snapshot: InAppLogDiagnosticSummary,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val parentDensity = LocalDensity.current
    val parentLayoutDirection = LocalLayoutDirection.current
    DialogSurface(onDismissRequest = onDismiss) {
        // A platform dialog can introduce a separate density scope. Retain the
        // larger caller text scale only on the same display density.
        val dialogDensity = LocalDensity.current
        val contentDensity = if (dialogDensity.density == parentDensity.density &&
            parentDensity.fontScale > dialogDensity.fontScale
        ) parentDensity else dialogDensity
        CompositionLocalProvider(
            LocalDensity provides contentDensity,
            LocalLayoutDirection provides parentLayoutDirection,
        ) {
            val tokens = MaterialTheme.nuvio
            Text(
                text = stringResource(Res.string.debug_diagnostics_title),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
            )
            Text(
                text = stringResource(Res.string.debug_diagnostics_snapshot_note),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stackedFacts = contentDensity.fontScale > 1.6f && maxWidth < 240.dp
                val wideFacts = contentDensity.fontScale <= 1.3f && maxWidth >= 420.dp
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s20)) {
                    DebugDiagnosticSection(stringResource(Res.string.debug_diagnostics_build)) {
                        Text(
                            text = stringResource(
                                Res.string.compose_about_version_format,
                                AppVersionConfig.VERSION_NAME,
                                AppVersionConfig.VERSION_CODE,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.colors.textPrimary,
                        )
                    }
                    DebugDiagnosticSection(stringResource(Res.string.debug_diagnostics_retained_logs)) {
                        Text(
                            text = stringResource(
                                Res.string.debug_diagnostics_retention,
                                snapshot.retainedCount,
                                snapshot.retainedLimit,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.colors.textSecondary,
                        )
                        if (wideFacts) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s16),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                InAppLogLevel.entries.chunked(2).forEach { levels ->
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                                    ) {
                                        levels.forEach { level ->
                                            DebugDiagnosticFact(
                                                label = stringResource(level.labelResource()),
                                                value = (snapshot.levelCounts[level] ?: 0).toString(),
                                                stacked = false,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            InAppLogLevel.entries.forEach { level ->
                                DebugDiagnosticFact(
                                    label = stringResource(level.labelResource()),
                                    value = (snapshot.levelCounts[level] ?: 0).toString(),
                                    stacked = stackedFacts,
                                )
                            }
                        }
                    }
                    val categories = InAppDiagnosticCategory.entries.filter { (snapshot.categoryCounts[it] ?: 0) > 0 }
                    if (categories.isNotEmpty()) {
                        DebugDiagnosticSection(stringResource(Res.string.debug_diagnostics_categories)) {
                            categories.forEach { category ->
                                DebugDiagnosticFact(
                                    label = stringResource(category.labelResource()),
                                    value = snapshot.categoryCounts.getValue(category).toString(),
                                    stacked = stackedFacts,
                                )
                            }
                        }
                    }
                    val startup = snapshot.startup
                    DebugDiagnosticSection(stringResource(Res.string.debug_diagnostics_startup)) {
                        if (startup.criticalPreloadMs == null && startup.postFrameWarmupMs == null &&
                            startup.warmupDurationMs.isEmpty() && !startup.recordedSlowCriticalWarning
                        ) {
                            Text(
                                text = stringResource(Res.string.debug_diagnostics_startup_unavailable),
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.colors.textSecondary,
                            )
                        } else {
                            startup.criticalPreloadMs?.let { duration ->
                                DebugDiagnosticFact(
                                    stringResource(Res.string.debug_diagnostics_critical_preload),
                                    stringResource(Res.string.debug_diagnostics_duration_ms, duration),
                                    stackedFacts,
                                )
                            }
                            startup.postFrameWarmupMs?.let { duration ->
                                DebugDiagnosticFact(
                                    stringResource(Res.string.debug_diagnostics_post_frame),
                                    stringResource(Res.string.debug_diagnostics_duration_ms, duration),
                                    stackedFacts,
                                )
                            }
                            if (startup.recordedSlowCriticalWarning) {
                                Text(
                                    text = stringResource(Res.string.debug_diagnostics_slow_preload),
                                modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.colors.textPrimary,
                                )
                            }
                            if (startup.warmupDurationMs.isNotEmpty()) {
                                Text(
                                    text = stringResource(Res.string.debug_diagnostics_warmup_note),
                                modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.colors.textSecondary,
                                )
                                startup.warmupDurationMs.entries
                                    .sortedWith(compareByDescending<Map.Entry<StartupWarmupOperation, Long>> { it.value }.thenBy { it.key.ordinal })
                                    .forEach { (operation, duration) ->
                                        DebugDiagnosticFact(
                                            stringResource(operation.labelResource()),
                                            stringResource(Res.string.debug_diagnostics_duration_ms, duration),
                                            stackedFacts,
                                        )
                                    }
                            }
                        }
                    }
                }
            }
            DialogButtons {
                DialogButton(
                    text = stringResource(Res.string.debug_diagnostics_refresh),
                    onClick = onRefresh,
                )
                DialogButton(
                    text = stringResource(Res.string.action_close),
                    onClick = onDismiss,
                    style = DialogButtonStyle.Primary,
                )
            }
        }
    }
}

@Composable
private fun DebugDiagnosticSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Text(
            text = title,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

@Composable
private fun DebugDiagnosticFact(label: String, value: String, stacked: Boolean) {
    val tokens = MaterialTheme.nuvio
    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2),
        ) {
            Text(label, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textSecondary)
            Text(value, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textSecondary)
            Text(value, style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun InAppLogLevel.labelResource(): StringResource = when (this) {
    InAppLogLevel.Debug -> Res.string.debug_diagnostics_level_debug
    InAppLogLevel.Info -> Res.string.debug_diagnostics_level_info
    InAppLogLevel.Warn -> Res.string.debug_diagnostics_level_warn
    InAppLogLevel.Error -> Res.string.debug_diagnostics_level_error
}

private fun InAppDiagnosticCategory.labelResource(): StringResource = when (this) {
    InAppDiagnosticCategory.Player -> Res.string.debug_diagnostics_category_player
    InAppDiagnosticCategory.Streams -> Res.string.debug_diagnostics_category_streams
    InAppDiagnosticCategory.Addon -> Res.string.debug_diagnostics_category_addons
    InAppDiagnosticCategory.Plugin -> Res.string.debug_diagnostics_category_plugins
    InAppDiagnosticCategory.Metadata -> Res.string.debug_diagnostics_category_metadata
    InAppDiagnosticCategory.Network -> Res.string.debug_diagnostics_category_network
    InAppDiagnosticCategory.App -> Res.string.debug_diagnostics_category_app
    InAppDiagnosticCategory.Other -> Res.string.debug_diagnostics_category_other
}

private fun StartupWarmupOperation.labelResource(): StringResource = when (this) {
    StartupWarmupOperation.DownloadsTransferStore -> Res.string.debug_diagnostics_warmup_transfer
    StartupWarmupOperation.DownloadsRepository -> Res.string.debug_diagnostics_warmup_downloads
    StartupWarmupOperation.LiveTv -> Res.string.debug_diagnostics_warmup_livetv
    StartupWarmupOperation.PlayerSettings -> Res.string.debug_diagnostics_warmup_player_settings
    StartupWarmupOperation.P2pSettings -> Res.string.debug_diagnostics_warmup_p2p_settings
    StartupWarmupOperation.Servers -> Res.string.debug_diagnostics_warmup_servers
    StartupWarmupOperation.MetaScreen -> Res.string.debug_diagnostics_warmup_details
    StartupWarmupOperation.Library -> Res.string.debug_diagnostics_warmup_library
}
