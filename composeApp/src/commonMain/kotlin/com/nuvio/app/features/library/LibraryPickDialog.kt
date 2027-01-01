package com.nuvio.app.features.library

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextDirection
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_pick_heading
import nuvio.composeapp.generated.resources.library_pick_note
import nuvio.composeapp.generated.resources.library_pick_another
import nuvio.composeapp.generated.resources.library_pick_open
import nuvio.composeapp.generated.resources.library_pick_close
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource

/** The chooser does not load artwork or open a player. Details requires a separate action. */
@Composable
internal fun LibraryPickDialog(
    batch: LibraryPickBatch,
    onOpen: (LibraryItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var index by remember(batch) { mutableIntStateOf(0) }
    val item = batch.items.getOrNull(index) ?: return
    AlertDialog(
        modifier = Modifier.testTag("library_pick_dialog"),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.library_pick_heading)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(Res.string.library_pick_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = listOfNotNull(
                        stringResource(if (item.type == "movie") Res.string.media_movie else Res.string.media_series),
                        safeLibraryPickReleaseLabel(item.releaseInfo),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (index + 1 < batch.items.size) {
                    TextButton(
                        onClick = {
                            if (batch.isCurrent()) index++ else onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("library_pick_another"),
                    ) { Text(stringResource(Res.string.library_pick_another)) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    batch.openIfCurrent(index, onOpen)
                    onDismiss()
                },
                modifier = Modifier.testTag("library_pick_open"),
            ) { Text(stringResource(Res.string.library_pick_open)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.library_pick_close)) }
        },
    )
}
