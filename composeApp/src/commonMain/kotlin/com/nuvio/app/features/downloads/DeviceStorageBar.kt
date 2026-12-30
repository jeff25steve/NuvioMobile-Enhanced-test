package com.nuvio.app.features.downloads

import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val STORAGE_REFRESH_INTERVAL_MS = 10_000L

@Composable
fun DeviceStorageBar(
    appDownloadsBytes: Long,
    modifier: Modifier = Modifier,
) {
    remember { DownloadsSettingsRepository.ensureLoaded() }
    val request by DownloadsSettingsRepository.storageLocationRequest.collectAsStateWithLifecycle()
    val stats = rememberSelectedStorageStats(
        request = request,
        active = LocalScreenActive.current,
        isCurrent = DownloadsSettingsRepository::isStorageLocationRequestCurrent,
        read = { location -> withContext(Dispatchers.Default) { DownloadsStoragePlatform.getDeviceStorageStats(location) } },
    )
    SelectedStorageBarContent(selectedStoragePresentation(appDownloadsBytes, stats), modifier)
}

/** The visible card owns exactly one location observation and one active polling lifetime. */
@Composable
internal fun rememberSelectedStorageStats(
    request: DownloadStorageLocationRequest?,
    active: Boolean,
    isCurrent: (DownloadStorageLocationRequest) -> Boolean,
    read: suspend (String?) -> DeviceStorageStats,
): DeviceStorageStats? {
    val latestRequest by rememberUpdatedState(request)
    val latestActive by rememberUpdatedState(active)
    val latestIsCurrent by rememberUpdatedState(isCurrent)
    val latestRead by rememberUpdatedState(read)
    val observed = remember(request, active) { mutableStateOf<DeviceStorageStats?>(null) }
    LaunchedEffect(request, active) {
        if (!active || request == null) return@LaunchedEffect
        val admitted: (DownloadStorageLocationRequest) -> Boolean = {
            latestActive && latestRequest === it && latestIsCurrent(it)
        }
        while (admitted(request)) {
            val result = readCurrentSelectedStorageStats(request, admitted) { latestRead(it) } ?: break
            if (!admitted(request)) break
            observed.value = result
            delay(STORAGE_REFRESH_INTERVAL_MS)
        }
    }
    return if (active && request != null && isCurrent(request)) observed.value else null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SelectedStorageBarContent(
    presentation: SelectedStoragePresentation,
    modifier: Modifier = Modifier,
) {
    val volume = presentation.volume
    val tokens = MaterialTheme.nuvio
    val usedColor = tokens.colors.accent
    val freeSpaceColor = tokens.colors.borderSubtle

    Surface(
        modifier = modifier.fillMaxWidth().testTag("selected-storage-card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(Res.string.downloads_storage_selected_volume),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (volume != null) {
                    Text(
                        text = stringResource(
                            Res.string.downloads_storage_available_of_total,
                            formatBytes(volume.freeBytes),
                            formatBytes(volume.totalBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (volume != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(freeSpaceColor)
                        .testTag("selected-storage-bar"),
                ) {
                    if (volume.usedFraction > 0f) {
                        StorageBarSegment(volume.usedFraction, usedColor, "selected-storage-used")
                    }
                    if (volume.freeFraction > 0f) {
                        StorageBarSegment(volume.freeFraction, freeSpaceColor, "selected-storage-free")
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (volume != null) {
                    StorageLegendItem(
                        color = usedColor,
                        label = stringResource(Res.string.downloads_storage_used_on_volume),
                        value = formatBytes(volume.usedBytes),
                    )
                    StorageLegendItem(
                        color = freeSpaceColor,
                        label = stringResource(Res.string.downloads_storage_available_on_volume),
                        value = formatBytes(volume.freeBytes),
                    )
                }
                // The repository's recorded bytes may include files on other
                // locations. Do not assign these bytes a segment of this volume.
                if (presentation.recordedDownloadsBytes != null) {
                    StorageLegendItem(
                        color = null,
                        label = stringResource(Res.string.downloads_storage_recorded_all_locations),
                        value = formatBytes(presentation.recordedDownloadsBytes),
                    )
                } else {
                    Text(
                        stringResource(Res.string.downloads_storage_recorded_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.StorageBarSegment(fraction: Float, color: Color, tag: String) {
    Box(
        modifier = Modifier
            .weight(fraction)
            .fillMaxHeight()
            .background(color).testTag(tag),
    )
}

@Composable
private fun StorageLegendItem(
    color: Color?,
    label: String,
    value: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (color != null) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Text(
            text = stringResource(Res.string.downloads_storage_legend_value, label, value),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
