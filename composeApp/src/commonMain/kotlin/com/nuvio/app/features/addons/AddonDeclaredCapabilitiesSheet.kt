package com.nuvio.app.features.addons

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataOwnershipChanges
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * This is a local inspection of the rendered row, not a network request or provider selection.
 * Never rebind a still displayed row to a newly captured owner after an ownership transition.
 */
@Composable
internal fun AddonDeclaredCapabilitiesAction(
    addon: ManagedAddon,
    rowKey: CapabilityRowIdentity,
    captureOwner: () -> MetadataAccessOwner? = ::captureMetadataAccessOwner,
    isCurrentRow: (ManagedAddon, MetadataAccessOwner) -> Boolean = AddonRepository::isCurrentCapabilityRow,
    rowChanges: Flow<AddonsUiState> = AddonRepository.uiState,
    ownerChanges: () -> Flow<Unit> = ::metadataOwnershipChanges,
) {
    val manifest = addon.manifest ?: return
    if (addon.isRefreshing) return
    val renderedOwner = remember(rowKey) { captureOwner() }
    var opened by remember(rowKey) { mutableStateOf(false) }
    val owner = renderedOwner
    TextButton(
        modifier = Modifier.heightIn(min = 48.dp).testTag("addon-declared-capabilities-action"),
        enabled = owner != null && isCurrentRow(addon, owner),
        onClick = {
            val current = captureOwner()
            opened = owner != null && current?.key == owner.key &&
                isCurrentRow(addon, owner)
        },
    ) {
        Text(stringResource(Res.string.addon_capabilities_title))
    }
    if (!opened || owner == null) return
    LaunchedEffect(rowKey, owner) {
        if (!isCurrentRow(addon, owner)) {
            opened = false
            return@LaunchedEffect
        }
        combine(rowChanges, ownerChanges()) { _, _ -> Unit }.collect {
            if (!isCurrentRow(addon, owner)) opened = false
        }
    }
    if (!isCurrentRow(addon, owner)) return
    val summary = remember(manifest) { manifest.declaredCapabilities() }
    AddonDeclaredCapabilitiesSheet(summary, enabled = addon.enabled, onDismiss = { opened = false })
}

/** Equal-looking replacement rows are still new publications, not an old modal grant. */
@Immutable
internal class CapabilityRowIdentity(private val row: ManagedAddon) {
    override fun equals(other: Any?): Boolean = other is CapabilityRowIdentity && row === other.row
    override fun hashCode(): Int = 0 // This key is only used for local equality, never storage or logging.
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddonDeclaredCapabilitiesSheet(
    summary: AddonDeclaredCapabilities,
    enabled: Boolean,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.screenHorizontal, vertical = 16.dp)
                .testTag("addon-declared-capabilities-sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.addon_capabilities_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
            )
            Text(
                stringResource(Res.string.addon_capabilities_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            if (!enabled) {
                Text(
                    stringResource(Res.string.addon_capabilities_disabled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textSecondary,
                )
            }
            CapabilityLine(stringResource(Res.string.addon_capabilities_catalog_count, summary.catalogCount))
            CapabilityHeading(stringResource(Res.string.addon_capabilities_default_types))
            DeclaredTypes(summary.defaultTypes, summary.otherDefaultTypeDeclarations.toLong())
            CapabilityLine(stringResource(Res.string.addon_capabilities_id_rules, summary.defaultIdRuleCount.toLong()))
            if (summary.resources.isEmpty()) {
                CapabilityLine(stringResource(Res.string.addon_capabilities_no_resources))
            }
            for (resource in summary.resources) {
                CapabilityHeading(resource.resource.localizedName())
                CapabilityLine(stringResource(Res.string.addon_capabilities_declarations, resource.declarationCount))
                DeclaredTypes(resource.types, resource.otherTypeDeclarations)
                CapabilityLine(stringResource(Res.string.addon_capabilities_id_rules, resource.idRuleCount))
                CapabilityLine(stringResource(Res.string.addon_capabilities_no_id_rules, resource.unrestrictedDeclarationCount))
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(Res.string.action_close))
            }
        }
    }
}

@Composable
private fun CapabilityHeading(text: String) {
    Text(
        text,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
}

@Composable
private fun CapabilityLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.nuvio.colors.textSecondary)
}

@Composable
private fun DeclaredTypes(types: List<DeclaredAddonType>, other: Long) {
    val known = types.map { it.localizedName() }
    if (known.isNotEmpty()) CapabilityLine(known.joinToString(" • "))
    if (other > 0) CapabilityLine(stringResource(Res.string.addon_capabilities_other_types, other))
    if (known.isEmpty() && other == 0L) CapabilityLine(stringResource(Res.string.addon_capabilities_no_types))
}

@Composable
private fun DeclaredAddonResource.localizedName(): String = stringResource(when (this) {
    DeclaredAddonResource.Catalogs -> Res.string.addon_capabilities_resource_catalogs
    DeclaredAddonResource.Metadata -> Res.string.addon_capabilities_resource_metadata
    DeclaredAddonResource.Streams -> Res.string.addon_capabilities_resource_streams
    DeclaredAddonResource.Subtitles -> Res.string.addon_capabilities_resource_subtitles
    DeclaredAddonResource.AddonCatalogs -> Res.string.addon_capabilities_resource_addon_catalogs
    DeclaredAddonResource.Player -> Res.string.addon_capabilities_resource_player
    DeclaredAddonResource.Library -> Res.string.addon_capabilities_resource_library
    DeclaredAddonResource.Other -> Res.string.addon_capabilities_resource_other
})

@Composable
private fun DeclaredAddonType.localizedName(): String = stringResource(when (this) {
    DeclaredAddonType.Movie -> Res.string.addon_capabilities_type_movie
    DeclaredAddonType.Series -> Res.string.addon_capabilities_type_series
    DeclaredAddonType.Person -> Res.string.addon_capabilities_type_person
    DeclaredAddonType.Tv -> Res.string.addon_capabilities_type_tv
})
