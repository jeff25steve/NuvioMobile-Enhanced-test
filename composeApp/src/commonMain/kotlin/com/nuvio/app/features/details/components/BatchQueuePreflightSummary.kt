package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedByteUnit
import com.nuvio.app.features.downloads.BatchQueuePreflight
import com.nuvio.app.features.downloads.formatBytes
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.batch_download_preflight_items
import nuvio.composeapp.generated.resources.batch_download_preflight_known_size
import nuvio.composeapp.generated.resources.batch_download_preflight_overflow
import nuvio.composeapp.generated.resources.batch_download_preflight_unknown_size
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

// Keep the existing download formatter for realistic totals. Its tenths-of-GB
// intermediate is an Int, so use exact bytes for larger, untrusted declarations.
private const val MAX_FORMATTED_DECLARED_BYTES = (Int.MAX_VALUE / 10L) * 1024L * 1024L * 1024L

@Composable
internal fun BatchQueuePreflightSummary(preflight: BatchQueuePreflight, modifier: Modifier = Modifier) {
    if (preflight.items.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val count = preflight.items.size
        Text(
            text = pluralStringResource(Res.plurals.batch_download_preflight_items, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        if (preflight.hasOverflow) {
            Text(
                text = stringResource(Res.string.batch_download_preflight_overflow),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (count > preflight.unknownSizeCount) {
            val bytes = preflight.knownDeclaredBytes
            val formatted = if (bytes <= MAX_FORMATTED_DECLARED_BYTES) formatBytes(bytes)
                else "$bytes ${localizedByteUnit("B")}"
            Text(
                text = stringResource(Res.string.batch_download_preflight_known_size, formatted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (preflight.unknownSizeCount > 0) {
            val unknown = preflight.unknownSizeCount
            Text(
                text = pluralStringResource(Res.plurals.batch_download_preflight_unknown_size, unknown, unknown),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
