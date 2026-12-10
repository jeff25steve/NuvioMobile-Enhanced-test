package com.nuvio.app.features.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSegmentedControl
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.shimmer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LibrarySourceSwitch(
    selectedMode: LibraryViewMode,
    showServers: Boolean,
    onModeSelected: (LibraryViewMode) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewModeSelected: ((LibraryViewMode) -> Unit)? = null,
) {
    val isPreview = onPreviewModeSelected != null
    val sourceSwitchGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY,
        preview = isPreview,
        platformSupported = if (isPreview) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val nativeSegmentedControlEnabled = isNativeLiquidGlassControlsAvailable() &&
        isLiquidGlassSurfaceEffectivelyEnabled(
            surface = LiquidGlassSurface.LIBRARY,
            preview = isPreview,
            platformSupported = true,
        )
    val sourceModes = buildList {
        add(LibraryViewMode.Saved)
        add(LibraryViewMode.Downloaded)
        add(LibraryViewMode.Cloud)
        if (showServers) add(LibraryViewMode.Servers)
    }
    val sourceLabels = sourceModes.map { mode ->
        when (mode) {
            LibraryViewMode.Saved -> stringResource(Res.string.library_source_saved)
            LibraryViewMode.Downloaded -> stringResource(Res.string.library_source_downloaded)
            LibraryViewMode.Cloud -> stringResource(Res.string.library_source_cloud)
            LibraryViewMode.Servers -> stringResource(Res.string.library_source_servers)
        }
    }
    val sourceSwitchModifier = modifier
        .fillMaxWidth()
        .heightIn(min = librarySourceSwitchMinimumHeight())

    LiquidGlassTextContrastScope(enabled = sourceSwitchGlassEnabled) {
        if (nativeSegmentedControlEnabled) {
            Row(
                modifier = sourceSwitchModifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NuvioNativeLiquidGlassSegmentedControl(
                    items = sourceLabels,
                    selectedIndex = sourceModes.indexOf(selectedMode).coerceAtLeast(0),
                    modifier = Modifier.weight(1f),
                    onSelectionChanged = { index ->
                        sourceModes.getOrNull(index)?.let { mode ->
                            onModeSelected(mode)
                            onPreviewModeSelected?.invoke(mode)
                        }
                    },
                )
            }
        } else {
            // Fixed-weight chips truncate translated labels (notably "Téléchargements") and
            // large text. Keep one row, let each tab take its natural width, and scroll only
            // when the selected destination would otherwise be outside the viewport.
            val sourceSwitchState = rememberLazyListState()
            val selectedIndex = sourceModes.indexOf(selectedMode).coerceAtLeast(0)
            LaunchedEffect(selectedMode, sourceModes.size) {
                val layoutInfo = snapshotFlow { sourceSwitchState.layoutInfo }
                    .first { info -> info.visibleItemsInfo.isNotEmpty() }
                val selectedTab = layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    item.key == selectedMode.name
                }
                val selectedTabIsFullyVisible = selectedTab?.let { item ->
                    librarySourceTabIsFullyVisible(
                        itemStartPx = item.offset,
                        itemEndPx = item.offset + item.size,
                        viewportStartPx = layoutInfo.viewportStartOffset,
                        viewportEndPx = layoutInfo.viewportEndOffset,
                    )
                } == true
                if (!selectedTabIsFullyVisible) {
                    sourceSwitchState.animateScrollToItem(selectedIndex)
                }
            }

            LazyRow(
                state = sourceSwitchState,
                modifier = sourceSwitchModifier
                    .selectableGroup()
                    .testTag("library_source_switch"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(
                    count = sourceModes.size,
                    key = { index -> sourceModes[index].name },
                    contentType = { "library_source_chip" },
                ) { index ->
                    val mode = sourceModes[index]
                    LibraryChip(
                        label = sourceLabels[index],
                        selected = selectedMode == mode,
                        glassSelection = sourceSwitchGlassEnabled,
                        compact = true,
                        modifier = Modifier
                            .widthIn(min = 72.dp)
                            .testTag("library_source_tab_${mode.name.lowercase()}"),
                        minimumTouchTargetHeight = 48.dp,
                        onClick = {
                            onModeSelected(mode)
                            onPreviewModeSelected?.invoke(mode)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun LibraryChip(
    label: String,
    selected: Boolean,
    loading: Boolean = false,
    error: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    glassSelection: Boolean = false,
    compact: Boolean = false,
    minimumTouchTargetHeight: Dp = 0.dp,
) {
    val colorScheme = MaterialTheme.colorScheme
    val chipShape = if (glassSelection) RoundedCornerShape(50.dp) else RoundedCornerShape(18.dp)
    Surface(
        modifier = modifier
            .heightIn(min = minimumTouchTargetHeight)
            .clip(chipShape)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            ),
        shape = chipShape,
        color = when {
            glassSelection && selected -> colorScheme.onSurface.copy(alpha = 0.15f)
            glassSelection -> Color.Transparent
            selected -> colorScheme.primaryContainer
            else -> colorScheme.surfaceContainerLow
        },
        border = when {
            glassSelection && selected -> BorderStroke(1.dp, colorScheme.onSurface.copy(alpha = 0.22f))
            selected && !glassSelection -> BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.45f))
            else -> null
        },
    ) {
        Row(
            modifier = if (expanded) {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 6.dp else 14.dp, vertical = 8.dp)
            } else {
                Modifier.padding(horizontal = if (compact) 6.dp else 14.dp, vertical = 8.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Center else Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                modifier = Modifier.shimmer(loading),
                style = if (compact) MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp)
                else MaterialTheme.typography.labelMedium,
                color = when {
                    error -> colorScheme.error
                    selected && glassSelection -> colorScheme.onSurface
                    selected -> colorScheme.onPrimaryContainer
                    else -> colorScheme.onSurfaceVariant
                },
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
