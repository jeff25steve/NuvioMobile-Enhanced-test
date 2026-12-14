package com.nuvio.app.features.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.LiquidGlassEffectDefaults
import com.nuvio.app.core.ui.glass.LiquidGlassEffectSettings
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewOverrides
import com.nuvio.app.core.ui.glass.LocalLiquidGlassPreviewSettings
import com.nuvio.app.core.ui.glass.effectiveLiquidGlassMaterial
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import com.nuvio.app.core.ui.shimmer
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun shouldAffectLibrarySourceSwitchTabIcons(isPreview: Boolean): Boolean = isPreview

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

    val previewSurfaceSettings = LocalLiquidGlassPreviewSettings.current
    val isGlassPreview = isPreview || previewSurfaceSettings != null ||
        LocalLiquidGlassPreviewOverrides.current != null
    val libraryGlassOverrides = if (isGlassPreview) {
        previewSurfaceSettings?.forSurface(LiquidGlassSurface.LIBRARY)
            ?: LocalLiquidGlassPreviewOverrides.current
            ?: LiquidGlassSettings.surfaceOverrides.forSurface(LiquidGlassSurface.LIBRARY)
    } else {
        LiquidGlassSettings.surfaceOverrides.forSurface(LiquidGlassSurface.LIBRARY)
    }
    val libraryGlassRecipe = liquidGlassSurfaceRecipe(
        surface = LiquidGlassSurface.LIBRARY,
        overrides = libraryGlassOverrides,
    )
    val libraryGlassMaterial = effectiveLiquidGlassMaterial(
        surface = LiquidGlassSurface.LIBRARY,
        material = libraryGlassOverrides.material,
        refractionSupported = isLiquidRefractionSupported(),
        cornerRadiusPercent = libraryGlassRecipe.cornerRadiusPercent,
    )
    val sourceSwitchGlassStyle = LiquidGlassStyle(
        material = libraryGlassMaterial,
        vibrancy = libraryGlassOverrides.withVibrancy ?: true,
        edgeHighlight = libraryGlassOverrides.withHighlight ?: LiquidGlassSurface.LIBRARY.defaultWithHighlight,
        shadow = libraryGlassOverrides.withShadow ?: LiquidGlassSurface.LIBRARY.defaultWithShadow,
        // The selected lens is the Jelly selector's defining interaction, independent of the
        // capsule's blur material. The per-surface refraction values below still govern its strength.
        selectionLens = true,
    )
    val sourceSwitchBarEffects = LiquidGlassEffectSettings(
        cornerRadiusPercent = libraryGlassRecipe.cornerRadiusPercent,
        blurRadiusDp = libraryGlassRecipe.blurRadiusDp,
        refractionHeightDp = libraryGlassRecipe.refractionHeightDp,
        refractionAmountDp = libraryGlassRecipe.refractionAmountDp,
        chromaticAberration = libraryGlassOverrides.chromaticAberration ?: false,
        depthEffect = libraryGlassOverrides.depthEffect ?: false,
        tintOpacity = libraryGlassRecipe.tintOpacity,
        affectFloatingBar = true,
    )
    val sourceSwitchSelectionEffects = LiquidGlassEffectDefaults.selectionLens.copy(
        cornerRadiusPercent = libraryGlassRecipe.cornerRadiusPercent,
        blurRadiusDp = 0f,
        refractionHeightDp = libraryGlassRecipe.refractionHeightDp,
        refractionAmountDp = libraryGlassRecipe.refractionAmountDp,
        chromaticAberration = libraryGlassOverrides.chromaticAberration ?: false,
        depthEffect = libraryGlassOverrides.depthEffect ?: LiquidGlassEffectDefaults.selectionLens.depthEffect,
        tintOpacity = 0f,
        // Icon refraction is an editor-preview affordance; production Library keeps its prior behaviour.
        affectTabIcons = shouldAffectLibrarySourceSwitchTabIcons(isPreview),
        affectFloatingBar = true,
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

    val navigationItems = sourceModes.mapIndexed { index, mode ->
        FloatingNavigationItem(
            label = sourceLabels[index],
            selected = selectedMode == mode,
            onClick = {
                onModeSelected(mode)
                onPreviewModeSelected?.invoke(mode)
            },
            icon = when (mode) {
                LibraryViewMode.Saved -> Icons.Rounded.BookmarkBorder
                LibraryViewMode.Downloaded -> Icons.Rounded.Download
                LibraryViewMode.Cloud -> Icons.Rounded.Cloud
                LibraryViewMode.Servers -> Icons.Rounded.Dns
            },
            testTag = "library_source_tab_${mode.name.lowercase()}",
        )
    }

    LiquidGlassTextContrastScope(enabled = sourceSwitchGlassEnabled) {
        FloatingNavigationBar(
            items = navigationItems,
            modifier = sourceSwitchModifier.testTag("library_source_switch"),
            backdrop = if (sourceSwitchGlassEnabled) LocalLiquidGlassBackdrop.current else null,
            glassStyle = sourceSwitchGlassStyle,
            liquidGlassBarEffects = sourceSwitchBarEffects,
            liquidGlassSelectionEffects = sourceSwitchSelectionEffects,
            contentPadding = PaddingValues(0.dp),
            compactSize = true,
            labelsOnly = true,
            previewGlass = isPreview,
        )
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
