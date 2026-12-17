package com.nuvio.app.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioDragHandle
import com.nuvio.app.core.ui.NuvioReorderableItem
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettings
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.mdblist.normalizeMdbListRatingOrder
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.settings_mdb_rating_order_description
import nuvio.composeapp.generated.resources.settings_mdb_rating_reorder
import nuvio.composeapp.generated.resources.settings_mdb_ratings_credentials_required
import nuvio.composeapp.generated.resources.settings_mdb_ratings_key_override_description
import nuvio.composeapp.generated.resources.settings_mdb_ratings_connected_account
import nuvio.composeapp.generated.resources.settings_mdb_api_key_label
import nuvio.composeapp.generated.resources.settings_mdb_api_key_title
import nuvio.composeapp.generated.resources.settings_mdb_enable_ratings
import nuvio.composeapp.generated.resources.settings_mdb_enable_ratings_description
import nuvio.composeapp.generated.resources.settings_mdb_section_api_key
import nuvio.composeapp.generated.resources.settings_mdb_section_rating_providers
import nuvio.composeapp.generated.resources.settings_mdb_section_title
import nuvio.composeapp.generated.resources.settings_mdb_show_on_hero
import nuvio.composeapp.generated.resources.settings_mdb_show_on_hero_description
import nuvio.composeapp.generated.resources.source_audience_score
import nuvio.composeapp.generated.resources.source_imdb
import nuvio.composeapp.generated.resources.source_letterboxd
import nuvio.composeapp.generated.resources.source_mal
import nuvio.composeapp.generated.resources.source_metacritic
import nuvio.composeapp.generated.resources.source_rotten_tomatoes
import nuvio.composeapp.generated.resources.source_tmdb
import nuvio.composeapp.generated.resources.source_trakt
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableCollectionItemScope

internal fun LazyListScope.mdbListSettingsContent(
    isTablet: Boolean,
    settings: MdbListSettings,
    highlightedSearchAnchorKey: String? = null,
) {
    val providerControlsEnabled = settings.enabled

    item {
        SettingsSection(
            title = stringResource(Res.string.settings_mdb_section_title),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_mdb_enable_ratings),
                    description = stringResource(Res.string.settings_mdb_enable_ratings_description),
                    checked = settings.enabled,
                    isTablet = isTablet,
                    searchAnchorKey = "mdb-enable",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    onCheckedChange = MdbListSettingsRepository::setEnabled,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_mdb_show_on_hero),
                    description = stringResource(Res.string.settings_mdb_show_on_hero_description),
                    checked = settings.showOnHero,
                    enabled = providerControlsEnabled,
                    isTablet = isTablet,
                    searchAnchorKey = "mdb-show-on-hero",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    onCheckedChange = MdbListSettingsRepository::setShowOnHero,
                )
                if (!settings.hasCredentials) {
                    SettingsGroupDivider(isTablet = isTablet)
                    MdbListInfoRow(
                        isTablet = isTablet,
                        text = stringResource(Res.string.settings_mdb_ratings_credentials_required),
                    )
                }
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.settings_mdb_section_api_key),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSearchAnchorContainer(
                    searchAnchorKey = "mdb-api-key",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                ) { anchorModifier ->
                    Box(modifier = anchorModifier.fillMaxWidth()) {
                        MdbListApiKeyRow(
                            isTablet = isTablet,
                            value = settings.apiKey,
                            usingConnectedAccount = settings.accountScope != null && !settings.hasApiKey,
                            onApiKeyCommitted = MdbListSettingsRepository::setApiKey,
                        )
                    }
                }
            }
        }
    }

    val orderedProviders = normalizeMdbListRatingOrder(settings.ratingOrder)

    item(key = MDBLIST_RATING_PROVIDERS_HEADER_KEY) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NuvioTokens.Radius.card),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NuvioSectionLabel(text = stringResource(Res.string.settings_mdb_section_rating_providers))
            Text(
                text = stringResource(Res.string.settings_mdb_rating_order_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    itemsIndexed(
        items = orderedProviders,
        key = { _, providerId -> mdbListRatingRowKey(providerId) },
    ) { index, providerId ->
        MdbListRatingProviderListEntry(
            providerId = providerId,
            checked = settings.isProviderEnabled(providerId),
            controlsEnabled = providerControlsEnabled,
            isFirst = index == 0,
            isLast = index == orderedProviders.lastIndex,
            isTablet = isTablet,
        )
    }
}

@Composable
private fun LazyItemScope.MdbListRatingProviderListEntry(
    providerId: String,
    checked: Boolean,
    controlsEnabled: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    isTablet: Boolean,
) {
    NuvioReorderableItem(
        key = mdbListRatingRowKey(providerId),
        enabled = controlsEnabled,
        compactOnDrag = false,
    ) { dragHandleScope, isDragging ->
        Column(
            modifier = Modifier.settingsCardSegment(
                isFirst = isFirst,
                isLast = isLast,
                isLifted = isDragging,
            ),
        ) {
            SettingsGroup(isTablet = isTablet) {
                ProviderRows(
                    isTablet = isTablet,
                    settings = settings,
                    controlsEnabled = providerControlsEnabled,
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                )
            }
            MdbListRatingProviderRow(
                title = stringResource(providerLabelResource(providerId)),
                checked = checked,
                enabled = controlsEnabled,
                isTablet = isTablet,
                dragHandleScope = dragHandleScope,
                onCheckedChange = { newValue ->
                    MdbListSettingsRepository.setProviderEnabled(providerId, newValue)
                },
            )
        }
    }
}

@Composable
private fun MdbListRatingProviderRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    isTablet: Boolean,
    dragHandleScope: ReorderableCollectionItemScope?,
    onCheckedChange: (Boolean) -> Unit,
    highlightedSearchAnchorKey: String?,
) {
    val tokens = MaterialTheme.nuvio
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 10.dp else 8.dp
    val contentAlpha = if (enabled) NuvioTokens.Opacity.visible else tokens.opacity.medium

    providers.forEachIndexed { index, (providerId, providerLabelRes) ->
        val searchAnchorKey = when (providerId) {
            MdbListMetadataService.PROVIDER_IMDB -> "mdb-imdb"
            MdbListMetadataService.PROVIDER_TMDB -> "mdb-tmdb"
            MdbListMetadataService.PROVIDER_TOMATOES -> "mdb-tomatoes"
            MdbListMetadataService.PROVIDER_METACRITIC -> "mdb-metacritic"
            MdbListMetadataService.PROVIDER_TRAKT -> "mdb-trakt"
            MdbListMetadataService.PROVIDER_LETTERBOXD -> "mdb-letterboxd"
            MdbListMetadataService.PROVIDER_AUDIENCE -> "mdb-audience"
            else -> null
        }
        SettingsSwitchRow(
            title = stringResource(providerLabelRes),
            checked = settings.isProviderEnabled(providerId),
            enabled = controlsEnabled,
            isTablet = isTablet,
            searchAnchorKey = searchAnchorKey,
            highlightedSearchAnchorKey = highlightedSearchAnchorKey,
            onCheckedChange = { checked ->
                MdbListSettingsRepository.setProviderEnabled(providerId, checked)
            },
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = tokens.colors.onAccent,
                    checkedTrackColor = tokens.colors.accent,
                    uncheckedThumbColor = tokens.colors.textMuted,
                    uncheckedTrackColor = tokens.colors.borderDefault,
                ),
            )
            if (enabled && dragHandleScope != null) {
                with(dragHandleScope) {
                    NuvioDragHandle(
                        contentDescription = stringResource(Res.string.settings_mdb_rating_reorder),
                        tint = tokens.colors.textMuted,
                    )
                }
            } else {
                IconButton(
                    onClick = {},
                    enabled = false,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(Res.string.settings_mdb_rating_reorder),
                        tint = tokens.colors.textMuted.copy(alpha = tokens.opacity.medium),
                    )
                }
            }
        }
    }
}

private fun providerLabelResource(providerId: String): StringResource = when (providerId) {
    MdbListMetadataService.PROVIDER_IMDB -> Res.string.source_imdb
    MdbListMetadataService.PROVIDER_TMDB -> Res.string.source_tmdb
    MdbListMetadataService.PROVIDER_TOMATOES -> Res.string.source_rotten_tomatoes
    MdbListMetadataService.PROVIDER_METACRITIC -> Res.string.source_metacritic
    MdbListMetadataService.PROVIDER_TRAKT -> Res.string.source_trakt
    MdbListMetadataService.PROVIDER_LETTERBOXD -> Res.string.source_letterboxd
    MdbListMetadataService.PROVIDER_AUDIENCE -> Res.string.source_audience_score
    MdbListMetadataService.PROVIDER_MAL -> Res.string.source_mal
    else -> Res.string.source_imdb
}

@Composable
private fun MdbListApiKeyRow(
    isTablet: Boolean,
    value: String,
    usingConnectedAccount: Boolean,
    onApiKeyCommitted: (String) -> Unit,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    var draft by rememberSaveable(value) { mutableStateOf(value) }
    val normalizedDraft = draft.trim()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.settings_mdb_api_key_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.settings_mdb_ratings_key_override_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (usingConnectedAccount) {
            Text(
                text = stringResource(Res.string.settings_mdb_ratings_connected_account),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        SettingsSecretTextField(
            value = draft,
            onValueChange = {
                draft = it
            },
            modifier = Modifier.fillMaxWidth(),
            label = stringResource(Res.string.settings_mdb_api_key_label),
        )

        Row(modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    draft = normalizedDraft
                    onApiKeyCommitted(normalizedDraft)
                },
                enabled = normalizedDraft != value,
            ) {
                Text(stringResource(Res.string.action_save))
            }
        }
    }
}

@Composable
private fun MdbListInfoRow(
    isTablet: Boolean,
    text: String,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 14.dp else 12.dp

    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
