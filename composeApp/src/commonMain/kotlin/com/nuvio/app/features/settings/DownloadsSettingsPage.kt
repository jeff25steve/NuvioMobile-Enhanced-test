package com.nuvio.app.features.settings

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.plugins.PluginRepositoryFrontend as PluginRepository
import com.nuvio.app.features.streams.StreamAutoPlaySource
import org.jetbrains.compose.resources.StringResource
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.downloads.DownloadConcurrencyLimit
import com.nuvio.app.features.downloads.DownloadPreferredResolution
import com.nuvio.app.features.downloads.SmartDownloadsSettings
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import com.nuvio.app.isIos
import nuvio.composeapp.generated.resources.smart_downloads_title
import nuvio.composeapp.generated.resources.smart_downloads_description
import nuvio.composeapp.generated.resources.smart_downloads_auto_next_title
import nuvio.composeapp.generated.resources.smart_downloads_auto_next_description
import nuvio.composeapp.generated.resources.smart_downloads_auto_delete_title
import nuvio.composeapp.generated.resources.smart_downloads_auto_delete_description
import nuvio.composeapp.generated.resources.smart_downloads_trigger_title
import nuvio.composeapp.generated.resources.smart_downloads_trigger_option_start
import nuvio.composeapp.generated.resources.smart_downloads_trigger_option_percent
import nuvio.composeapp.generated.resources.smart_downloads_source_scope_title
import nuvio.composeapp.generated.resources.settings_playback_source_scope_all_sources
import nuvio.composeapp.generated.resources.settings_playback_source_scope_all_addons
import nuvio.composeapp.generated.resources.settings_playback_source_scope_installed_addons_only
import nuvio.composeapp.generated.resources.settings_playback_source_scope_enabled_plugins_only
import nuvio.composeapp.generated.resources.settings_playback_allowed_addons
import nuvio.composeapp.generated.resources.settings_playback_allowed_plugins
import nuvio.composeapp.generated.resources.settings_playback_all_addons
import nuvio.composeapp.generated.resources.settings_playback_all_plugins
import nuvio.composeapp.generated.resources.settings_playback_selected_count
import nuvio.composeapp.generated.resources.downloads_legacy_mode_description
import nuvio.composeapp.generated.resources.downloads_legacy_mode_title
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.settings_downloads_location_private
import nuvio.composeapp.generated.resources.settings_downloads_location_reset
import nuvio.composeapp.generated.resources.downloads_allow_mobile_data_description
import nuvio.composeapp.generated.resources.downloads_allow_mobile_data_title
import nuvio.composeapp.generated.resources.downloads_max_concurrent_shows_title
import nuvio.composeapp.generated.resources.downloads_preferred_resolution_title
import nuvio.composeapp.generated.resources.downloads_show_download_button_description
import nuvio.composeapp.generated.resources.downloads_show_download_button_title
import nuvio.composeapp.generated.resources.settings_downloads_location_title
import nuvio.composeapp.generated.resources.downloads_max_concurrent_title
import nuvio.composeapp.generated.resources.downloads_max_series_episode_concurrent_title
import org.jetbrains.compose.resources.pluralStringResource
import nuvio.composeapp.generated.resources.downloads_count
import nuvio.composeapp.generated.resources.downloads_episodes_count
import nuvio.composeapp.generated.resources.downloads_shows_count
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.downloadsSettingsContent(
    isTablet: Boolean,
    highlightedSearchAnchorKey: String? = null,
) {
    item {
        remember { DownloadsSettingsRepository.ensureLoaded() }
        val downloadLocationUri by DownloadsSettingsRepository.downloadLocationUri.collectAsStateWithLifecycle()
        val allowMobileData by DownloadsSettingsRepository.allowMobileDataDownloads.collectAsStateWithLifecycle()
        val showDownloadButton by DownloadsSettingsRepository.showDownloadButton.collectAsStateWithLifecycle()
        val preferredResolution by DownloadsSettingsRepository.preferredResolution.collectAsStateWithLifecycle()
        val concurrencyLimits by DownloadsSettingsRepository.concurrencyLimits.collectAsStateWithLifecycle()
        val legacyDownloads by DownloadsSettingsRepository.legacyDownloads.collectAsStateWithLifecycle()
        val smartDownloads by DownloadsSettingsRepository.smartDownloadsPreferences.collectAsStateWithLifecycle()
        val pluginsEnabled = AppFeaturePolicy.pluginsEnabled
        var showPicker by remember { mutableStateOf(false) }
        var showResolutionDialog by remember { mutableStateOf(false) }
        var showSmartTriggerDialog by remember { mutableStateOf(false) }
        var showSmartScopeDialog by remember { mutableStateOf(false) }
        var showSmartAddonsDialog by remember { mutableStateOf(false) }
        var showSmartPluginsDialog by remember { mutableStateOf(false) }

        SettingsSection(
            title = stringResource(Res.string.compose_settings_root_downloads_title),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.smart_downloads_title),
                    searchAnchorKey = "smart-downloads",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = stringResource(Res.string.smart_downloads_description),
                    checked = smartDownloads.enabled,
                    isTablet = isTablet,
                    onCheckedChange = DownloadsSettingsRepository::setSmartDownloadsEnabled,
                )
                if (smartDownloads.enabled) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.smart_downloads_auto_next_title),
                        searchAnchorKey = "smart-downloads-auto-next",
                        highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                        description = stringResource(Res.string.smart_downloads_auto_next_description),
                        checked = smartDownloads.autoDownloadNext,
                        isTablet = isTablet,
                        onCheckedChange = DownloadsSettingsRepository::setSmartAutoDownloadNext,
                    )
                    if (smartDownloads.autoDownloadNext) {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsNavigationRow(
                            title = stringResource(Res.string.smart_downloads_trigger_title),
                            description = smartTriggerLabel(smartDownloads.autoDownloadTriggerPercent),
                            isTablet = isTablet,
                            onClick = { showSmartTriggerDialog = true },
                        )
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsNavigationRow(
                            title = stringResource(Res.string.smart_downloads_source_scope_title),
                            description = stringResource(
                                when (smartDownloads.sourceScope) {
                                    StreamAutoPlaySource.ALL_SOURCES -> if (pluginsEnabled) {
                                        Res.string.settings_playback_source_scope_all_sources
                                    } else {
                                        Res.string.settings_playback_source_scope_all_addons
                                    }
                                    StreamAutoPlaySource.INSTALLED_ADDONS_ONLY ->
                                        Res.string.settings_playback_source_scope_installed_addons_only
                                    StreamAutoPlaySource.ENABLED_PLUGINS_ONLY ->
                                        Res.string.settings_playback_source_scope_enabled_plugins_only
                                },
                            ),
                            isTablet = isTablet,
                            onClick = { showSmartScopeDialog = true },
                        )
                        if (smartDownloads.sourceScope != StreamAutoPlaySource.ENABLED_PLUGINS_ONLY) {
                            SettingsGroupDivider(isTablet = isTablet)
                            SettingsNavigationRow(
                                title = stringResource(Res.string.settings_playback_allowed_addons),
                                description = smartSelectionLabel(smartDownloads.selectedAddons, Res.string.settings_playback_all_addons),
                                isTablet = isTablet,
                                onClick = { showSmartAddonsDialog = true },
                            )
                        }
                        if (pluginsEnabled && smartDownloads.sourceScope != StreamAutoPlaySource.INSTALLED_ADDONS_ONLY) {
                            SettingsGroupDivider(isTablet = isTablet)
                            SettingsNavigationRow(
                                title = stringResource(Res.string.settings_playback_allowed_plugins),
                                description = smartSelectionLabel(smartDownloads.selectedPlugins, Res.string.settings_playback_all_plugins),
                                isTablet = isTablet,
                                onClick = { showSmartPluginsDialog = true },
                            )
                        }
                    }
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.smart_downloads_auto_delete_title),
                        searchAnchorKey = "smart-downloads-auto-delete",
                        highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                        description = stringResource(Res.string.smart_downloads_auto_delete_description),
                        checked = smartDownloads.autoDeleteWatched,
                        isTablet = isTablet,
                        onCheckedChange = DownloadsSettingsRepository::setSmartAutoDeleteWatched,
                    )
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.downloads_preferred_resolution_title),
                    description = stringResource(preferredResolution.label),
                    isTablet = isTablet,
                    onClick = { showResolutionDialog = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                listOf(
                    DownloadConcurrencyLimit.TotalDownloads,
                    DownloadConcurrencyLimit.ConcurrentShows,
                    DownloadConcurrencyLimit.EpisodesPerShow,
                ).forEach { limit ->
                    ConcurrencyLimitRow(
                        limit = limit,
                        value = concurrencyLimits.getValue(limit),
                        isTablet = isTablet,
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                }
                SettingsSwitchRow(
                    title = stringResource(Res.string.downloads_allow_mobile_data_title),
                    searchAnchorKey = "downloads-allow-mobile-data",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = stringResource(Res.string.downloads_allow_mobile_data_description),
                    checked = allowMobileData,
                    isTablet = isTablet,
                    onCheckedChange = DownloadsSettingsRepository::setAllowMobileDataDownloads,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.downloads_show_download_button_title),
                    searchAnchorKey = "downloads-show-download-button",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = stringResource(Res.string.downloads_show_download_button_description),
                    checked = showDownloadButton,
                    isTablet = isTablet,
                    onCheckedChange = DownloadsSettingsRepository::setShowDownloadButton,
                )
                if (isIos) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.downloads_legacy_mode_title),
                        description = stringResource(Res.string.downloads_legacy_mode_description),
                        checked = legacyDownloads,
                        isTablet = isTablet,
                        onCheckedChange = DownloadsSettingsRepository::setLegacyDownloads,
                    )
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_downloads_location_title),
                    searchAnchorKey = "download-location",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = downloadLocationUri?.let { formatUriForDisplay(it) } ?: stringResource(Res.string.settings_downloads_location_private),
                    isTablet = isTablet,
                    onClick = { showPicker = true },
                )
                if (downloadLocationUri != null) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsClickableRow(
                        title = stringResource(Res.string.settings_downloads_location_reset),
                        isTablet = isTablet,
                        onClick = { DownloadsSettingsRepository.setDownloadLocationUri(null) },
                    )
                }
            }
        }

        if (showSmartScopeDialog) {
            StreamAutoPlaySourceDialog(
                pluginsEnabled = pluginsEnabled,
                selectedSource = smartDownloads.sourceScope,
                onSourceSelected = {
                    DownloadsSettingsRepository.setSmartSourceScope(it)
                    showSmartScopeDialog = false
                },
                onDismiss = { showSmartScopeDialog = false },
            )
        }

        if (showSmartAddonsDialog) {
            val addonUiState by AddonRepository.uiState.collectAsStateWithLifecycle()
            val addonNames = addonUiState.addons
                .enabledAddons()
                .filter { addon -> addon.manifest?.resources?.any { it.name == "stream" } == true }
                .mapNotNull { addon -> addon.displayTitle.ifBlank { addon.manifest?.name.orEmpty() }.takeIf { it.isNotBlank() } }
                .distinct()
                .sorted()
            StreamAutoPlayProviderSelectionDialog(
                title = stringResource(Res.string.settings_playback_allowed_addons),
                allLabel = stringResource(Res.string.settings_playback_all_addons),
                items = addonNames,
                selectedItems = smartDownloads.selectedAddons,
                onSelectionSaved = {
                    DownloadsSettingsRepository.setSmartSelectedAddons(it)
                    showSmartAddonsDialog = false
                },
                onDismiss = { showSmartAddonsDialog = false },
            )
        }

        if (pluginsEnabled && showSmartPluginsDialog) {
            val pluginUiState by PluginRepository.uiState.collectAsStateWithLifecycle()
            val pluginNames = pluginUiState.scrapers
                .filter { it.enabled }
                .map { it.name }
                .distinct()
                .sorted()
            StreamAutoPlayProviderSelectionDialog(
                title = stringResource(Res.string.settings_playback_allowed_plugins),
                allLabel = stringResource(Res.string.settings_playback_all_plugins),
                items = pluginNames,
                selectedItems = smartDownloads.selectedPlugins,
                onSelectionSaved = {
                    DownloadsSettingsRepository.setSmartSelectedPlugins(it)
                    showSmartPluginsDialog = false
                },
                onDismiss = { showSmartPluginsDialog = false },
            )
        }

        if (showSmartTriggerDialog) {
            SettingsChoiceDialog(
                title = stringResource(Res.string.smart_downloads_trigger_title),
                options = SmartDownloadsSettings.TRIGGER_PERCENT_OPTIONS,
                selected = smartDownloads.autoDownloadTriggerPercent,
                label = { smartTriggerLabel(it) },
                onSelect = {
                    DownloadsSettingsRepository.setSmartAutoDownloadTriggerPercent(it)
                    showSmartTriggerDialog = false
                },
                onDismiss = { showSmartTriggerDialog = false },
            )
        }

        if (showResolutionDialog) {
            SettingsChoiceDialog(
                title = stringResource(Res.string.downloads_preferred_resolution_title),
                options = DownloadPreferredResolution.entries,
                selected = preferredResolution,
                label = { stringResource(it.label) },
                onSelect = {
                    DownloadsSettingsRepository.setPreferredResolution(it)
                    showResolutionDialog = false
                },
                onDismiss = { showResolutionDialog = false },
            )
        }

        if (showPicker) {
            DownloadLocationPicker(
                onLocationSelected = { uri ->
                    DownloadsSettingsRepository.setDownloadLocationUri(uri)
                    showPicker = false
                },
                onDismiss = { showPicker = false },
            )
        }
    }
}

@Composable
internal expect fun DownloadLocationPicker(
    onLocationSelected: (uri: String) -> Unit,
    onDismiss: () -> Unit,
)

internal expect fun formatUriForDisplay(uri: String): String

/** A settings row for a download concurrency limit, with its own picker dialog. */
@Composable
private fun ConcurrencyLimitRow(
    limit: DownloadConcurrencyLimit,
    value: Int,
    isTablet: Boolean,
) {
    val (titleRes, countLabel) = when (limit) {
        DownloadConcurrencyLimit.TotalDownloads ->
            Res.string.downloads_max_concurrent_title to Res.plurals.downloads_count
        DownloadConcurrencyLimit.ConcurrentShows ->
            Res.string.downloads_max_concurrent_shows_title to Res.plurals.downloads_shows_count
        DownloadConcurrencyLimit.EpisodesPerShow ->
            Res.string.downloads_max_series_episode_concurrent_title to Res.plurals.downloads_episodes_count
    }
    val title = stringResource(titleRes)
    var showDialog by remember { mutableStateOf(false) }
    val formatCount: @Composable (Int) -> String = { count ->
        pluralStringResource(countLabel, count, count)
    }

    SettingsNavigationRow(
        title = title,
        description = formatCount(value),
        isTablet = isTablet,
        onClick = { showDialog = true },
    )

    if (showDialog) {
        SettingsChoiceDialog(
            title = title,
            options = (1..DownloadConcurrencyLimit.MAX_VALUE).toList(),
            selected = value,
            label = formatCount,
            onSelect = {
                DownloadsSettingsRepository.setConcurrencyLimit(limit, it)
                showDialog = false
            },
            onDismiss = { showDialog = false },
        )
    }
}

@Composable
private fun smartTriggerLabel(percent: Int): String =
    if (percent == SmartDownloadsSettings.START_TRIGGER_PERCENT) {
        stringResource(Res.string.smart_downloads_trigger_option_start)
    } else {
        stringResource(Res.string.smart_downloads_trigger_option_percent, percent)
    }

@Composable
private fun smartSelectionLabel(selected: Set<String>, allLabel: StringResource): String =
    if (selected.isEmpty()) {
        stringResource(allLabel)
    } else {
        stringResource(Res.string.settings_playback_selected_count, selected.size)
    }
