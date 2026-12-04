package com.nuvio.app.features.library

import androidx.compose.runtime.getValue

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import com.nuvio.app.features.downloads.formatDownloadPercent
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.i18n.localizedByteUnit
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import kotlinx.coroutines.flow.first
import com.nuvio.app.core.ui.rememberScreenActiveInfiniteFloat
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong

@Composable
internal fun CloudLibraryRow(
    item: CloudLibraryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    val playableCount = item.playableFiles.size
    val colorScheme = MaterialTheme.colorScheme
    val tokens = MaterialTheme.nuvio
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = RoundedCornerShape(20.dp),
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val openItem = {
        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
        onClick()
    }
    val cloudActionDescription = if (playableCount > 1) {
        stringResource(Res.string.cloud_library_choose_file_for, item.name)
    } else {
        stringResource(Res.string.cloud_library_play_item, item.name)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.18f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_CARDS) {
                    Modifier.border(2.dp, colorScheme.primary, glassShape)
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                if (playableCount > 0) contentDescription = cloudActionDescription
            }
            .clickable(
                enabled = playableCount > 0,
                role = Role.Button,
                onClick = openItem,
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
        contentColor = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
        border = if (renderGlass) null else BorderStroke(
            1.dp,
            colorScheme.outlineVariant.copy(alpha = 0.38f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = cloudLibrarySubtitle(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (renderGlass) tokens.colors.textSecondary else colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (playableCount > 0) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        color = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playableCount > 1) {
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CloudLibraryMetadataPill(label = item.providerName)
                CloudLibraryMetadataPill(label = cloudLibraryTypeLabel(item.type))
            }

            Text(
                text = cloudLibraryStatusLine(item),
                style = MaterialTheme.typography.labelMedium,
                color = if (renderGlass) tokens.colors.textMuted else colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            item.progressFraction?.takeIf { it in 0f..0.999f }?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = colorScheme.primary,
                    trackColor = colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryMetadataPill(label: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Emits a Cloud file picker into the Library's existing LazyColumn. The header and file rows
 * are separate stable items, so a large remote archive never creates a nested vertical scroller
 * or eagerly composes every playable file.
 */
internal fun LazyListScope.cloudLibraryFilePickerContent(
    cloudItem: CloudLibraryItem,
    keyPrefix: String,
    onBack: () -> Unit,
    onFileSelected: (CloudLibraryFile) -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    item(key = "$keyPrefix-header", contentType = "cloud_file_picker_header") {
        LiquidGlassTextContrastScope(enabled = glassEnabled) {
            CloudLibraryFilePickerHeader(
                item = cloudItem,
                onBack = onBack,
                modifier = modifier,
                glassEnabled = glassEnabled,
                previewGlass = previewGlass,
                selectedPreviewSurface = selectedPreviewSurface,
            )
        }
    }

    val files = cloudItem.playableFiles
    if (files.isEmpty()) {
        item(key = "$keyPrefix-empty", contentType = "cloud_file_picker_empty") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.cloud_library_no_files_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(Res.string.cloud_library_no_files_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        items(
            items = files,
            key = { file -> "$keyPrefix-file-${file.stableKey}" },
            contentType = { "cloud_library_file_row" },
        ) { file ->
            LiquidGlassTextContrastScope(enabled = glassEnabled) {
                CloudLibraryFileRow(
                    file = file,
                    onClick = { onFileSelected(file) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    glassEnabled = glassEnabled,
                    previewGlass = previewGlass,
                    onPreviewSurfaceSelected = onPreviewSurfaceSelected,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryFilePickerHeader(
    item: CloudLibraryItem,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
) {
    val tokens = MaterialTheme.nuvio
    val colorScheme = MaterialTheme.colorScheme
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = MaterialTheme.shapes.medium,
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.18f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else Modifier,
            )
            .then(
                if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_CARDS) {
                    Modifier.border(2.dp, colorScheme.primary, glassShape)
                } else Modifier,
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(Res.string.cloud_library_file_picker_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudLibraryMetadataPill(label = item.providerName)
                    CloudLibraryMetadataPill(label = cloudLibraryTypeLabel(item.type))
                }
            }
        }
    }
}

@Composable
private fun CloudLibraryFileRow(
    file: CloudLibraryFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val colorScheme = MaterialTheme.colorScheme
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = RoundedCornerShape(16.dp),
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val fileActionDescription = stringResource(Res.string.cloud_library_play_file_named, file.name)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.16f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = fileActionDescription
            }
            .clickable(
                role = Role.Button,
                onClick = {
                    onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
                    onClick()
                },
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
        border = if (renderGlass) null else BorderStroke(
            1.dp,
            colorScheme.outlineVariant.copy(alpha = 0.32f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val fileDetail = file.sizeBytes?.let(::formatCloudBytes)
                    ?: file.mimeType?.takeIf(String::isNotBlank)
                if (!fileDetail.isNullOrBlank()) {
                    Text(
                        text = fileDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (renderGlass) tokens.colors.textSecondary else colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = colorScheme.primaryContainer,
                contentColor = colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun cloudLibrarySubtitle(item: CloudLibraryItem): String {
    val fileLine = when (val playableCount = item.playableFiles.size) {
        0 -> stringResource(Res.string.cloud_library_no_playable_files)
        1 -> item.playableFiles.first().name
        else -> stringResource(Res.string.cloud_library_playable_file_count, playableCount)
    }
    return fileLine
}

@Composable
private fun cloudLibraryStatusLine(item: CloudLibraryItem): String {
    val fallback = if (item.playableFiles.isEmpty()) {
        stringResource(Res.string.cloud_library_no_playable_files)
    } else {
        stringResource(Res.string.cloud_library_status_ready)
    }
    return listOfNotNull(
        item.status?.toDisplayStatus(),
        item.sizeBytes?.let(::formatCloudBytes),
        item.progressFraction?.let { formatDownloadPercent(it) },
    ).joinToString(" • ").ifBlank { fallback }
}

@Composable
internal fun cloudLibraryTypeLabel(type: CloudLibraryItemType): String =
    when (type) {
        CloudLibraryItemType.Torrent -> stringResource(Res.string.cloud_library_type_torrents)
        CloudLibraryItemType.Usenet -> stringResource(Res.string.cloud_library_type_usenet)
        CloudLibraryItemType.WebDownload -> stringResource(Res.string.cloud_library_type_web)
        CloudLibraryItemType.File -> stringResource(Res.string.cloud_library_type_files)
    }

internal fun formatCloudBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 ${localizedByteUnit("B")}"
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    val value = bytes.toDouble()
    fun formatted(unit: Double): String {
        // Keep output in ordinary decimal notation even for very large Long byte counts.
        val tenths = ((value / unit) * 10.0).roundToLong()
        return "${tenths / 10}.${tenths % 10}"
    }
    return when {
        value >= gib -> "${formatted(gib)} ${localizedByteUnit("GB")}"
        value >= mib -> "${formatted(mib)} ${localizedByteUnit("MB")}"
        value >= kib -> "${formatted(kib)} ${localizedByteUnit("KB")}"
        else -> "$bytes ${localizedByteUnit("B")}"
    }
}

private fun String.toDisplayStatus(): String =
    replace('_', ' ')
        .lowercase()
        .replaceFirstChar { it.titlecase() }

@Composable
internal fun CloudLibrarySkeletonToolbar(
    modifier: Modifier = Modifier,
) {
    val brush = rememberCloudLibrarySkeletonBrush()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CloudSkeletonBlock(brush = brush, width = 112.dp, height = 36.dp, cornerRadius = 12.dp)
            CloudSkeletonBlock(brush = brush, width = 92.dp, height = 36.dp, cornerRadius = 12.dp)
        }
    }
}

@Composable
internal fun CloudLibrarySkeletonRow(
    modifier: Modifier = Modifier,
) {
    val brush = rememberCloudLibrarySkeletonBrush()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.74f),
                        height = 18.dp,
                        cornerRadius = 6.dp,
                    )
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.9f),
                        height = 14.dp,
                        cornerRadius = 6.dp,
                    )
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.52f),
                        height = 12.dp,
                        cornerRadius = 6.dp,
                    )
                }
                CloudSkeletonBlock(brush = brush, width = 48.dp, height = 48.dp, cornerRadius = 24.dp)
            }
        }
    }
}

@Composable
private fun rememberCloudLibrarySkeletonBrush(): Brush {
    val shimmerColors = listOf(
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
    )
    val translateAnim by rememberScreenActiveInfiniteFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
    )
    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(translateAnim - 200f, 0f),
        end = Offset(translateAnim, 0f),
    )
}

@Composable
private fun CloudSkeletonBlock(
    brush: Brush,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp,
    cornerRadius: Dp,
) {
    val sizeModifier = if (width != null) {
        modifier.size(width = width, height = height)
    } else {
        modifier.height(height)
    }
    Box(
        modifier = sizeModifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush),
    )
}
