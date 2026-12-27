package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.AudioLanguageOption
import com.nuvio.app.features.player.AudioOutputChannels
import com.nuvio.app.features.player.AvailableLanguageOptions
import com.nuvio.app.features.player.IosAudioOutputMode
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.NightMode
import com.nuvio.app.features.player.androidNightMode
import com.nuvio.app.features.player.effectiveDownmixEnabled
import com.nuvio.app.features.player.languageLabelForCode
import com.nuvio.app.isIos
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.player.PlayerSettingsUiState

@Composable
internal fun PlaybackAudioSettings(
    isTablet: Boolean,
    settings: PlayerSettingsUiState,
    highlightedSearchAnchorKey: String? = null,
) {
    var showPreferredAudioDialog by remember { mutableStateOf(false) }
    var showSecondaryAudioDialog by remember { mutableStateOf(false) }
    var showIosAudioOutputDialog by remember { mutableStateOf(false) }
    var showDownmixChannelsDialog by remember { mutableStateOf(false) }
    var showNightModeStrengthDialog by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(if (isTablet) 18.dp else 12.dp)) {
        SettingsSection(
            title = stringResource(Res.string.settings_playback_page_audio),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_preferred_audio_language),
                    searchAnchorKey = "playback-audio-preferred-language",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = when (settings.preferredAudioLanguage) {
                        AudioLanguageOption.DEFAULT -> stringResource(Res.string.settings_playback_option_default)
                        AudioLanguageOption.DEVICE -> stringResource(Res.string.settings_playback_option_device_language)
                        AudioLanguageOption.ORIGINAL -> stringResource(Res.string.settings_playback_option_original)
                        else -> languageLabelForCode(settings.preferredAudioLanguage)
                    },
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onClick = { showPreferredAudioDialog = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_secondary_audio_language),
                    searchAnchorKey = "playback-audio-secondary-language",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = languageLabelForCode(settings.secondaryPreferredAudioLanguage),
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onClick = { showSecondaryAudioDialog = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_playback_night_mode_button),
                    searchAnchorKey = "playback-audio-night-mode-button",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    description = stringResource(Res.string.settings_playback_night_mode_button_description),
                    checked = settings.nightModeButtonEnabled,
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setNightModeButtonEnabled,
                )
                if (!isIos) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_playback_night_mode_strength),
                        description = stringResource(
                            Res.string.settings_playback_night_mode_strength_description,
                            nightModeStrengthLabel(settings.androidNightMode),
                        ),
                        searchAnchorKey = "playback-audio-night-mode-strength",
                        highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                        enabled = !settings.externalPlayerEnabled && settings.nightModeButtonEnabled,
                        isTablet = isTablet,
                        onClick = { showNightModeStrengthDialog = true },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_remember_audio_delay),
                    searchAnchorKey = "playback-audio-remember-delay",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                        description = stringResource(Res.string.settings_playback_remember_audio_delay_description),
                        checked = settings.rememberAudioDelayPerDevice,
                        enabled = !settings.externalPlayerEnabled,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setRememberAudioDelayPerDevice,
                    )
                }
            }
        }

        if (!isIos) {
            // The downmix runs in the app's FFmpeg decoder, which ExoPlayer only prefers with that decoder priority.
            val downmixAvailable = !settings.externalPlayerEnabled &&
                settings.androidPlaybackEngine != AndroidPlaybackEngine.Libmpv &&
                settings.decoderPriority == 2
            SettingsSection(
                title = stringResource(Res.string.settings_playback_downmix_section),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_downmix),
                    searchAnchorKey = "playback-audio-downmix",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                        description = stringResource(Res.string.settings_playback_downmix_description),
                        checked = settings.effectiveDownmixEnabled,
                        enabled = downmixAvailable,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setDownmixEnabled,
                    )
                    if (settings.effectiveDownmixEnabled) {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsNavigationRow(
                            title = stringResource(Res.string.settings_playback_downmix_channels),
                    searchAnchorKey = "playback-audio-downmix-channels",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                            description = settings.audioOutputChannels.settingValue,
                            enabled = downmixAvailable,
                            isTablet = isTablet,
                            onClick = { showDownmixChannelsDialog = true },
                        )
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsSwitchRow(
                            title = stringResource(Res.string.settings_playback_downmix_maintain_volume),
                    searchAnchorKey = "playback-audio-downmix-maintain-volume",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                            description = stringResource(Res.string.settings_playback_downmix_maintain_volume_description),
                            checked = settings.maintainOriginalAudioOnDownmix,
                            enabled = downmixAvailable,
                            isTablet = isTablet,
                            onCheckedChange = PlayerSettingsRepository::setMaintainOriginalAudioOnDownmix,
                        )
                    }
                }
            }
        }

        if (isIos) {
            SettingsSection(
                title = stringResource(Res.string.settings_playback_ios_audio_output_section),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_playback_ios_audio_output),
                    searchAnchorKey = "playback-audio-ios-output",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                        description = settings.iosAudioOutputMode.label,
                        isTablet = isTablet,
                        onClick = { showIosAudioOutputDialog = true },
                    )
                }
            }
        }
    }

    if (showNightModeStrengthDialog && !isIos) {
        // Four fixed choices do not need a LazyColumn nested inside DialogSurface's
        // vertical scroll container. Keep all choices reachable in the existing dialog style.
        DialogSurface(
            title = stringResource(Res.string.settings_playback_night_mode_strength),
            onDismissRequest = { showNightModeStrengthDialog = false },
        ) {
            NightMode.entries.forEach { mode ->
                DialogOption(
                    text = nightModeStrengthLabel(mode),
                    selected = settings.androidNightMode == mode,
                    onClick = {
                        PlayerSettingsRepository.setAndroidNightMode(mode)
                        showNightModeStrengthDialog = false
                    },
                )
            }
            DialogButtons {
                DialogButton(
                    text = stringResource(Res.string.action_done),
                    onClick = { showNightModeStrengthDialog = false },
                )
            }
        }
    }

    if (showDownmixChannelsDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_downmix_channels),
            options = AudioOutputChannels.entries,
            selected = settings.audioOutputChannels,
            label = { it.settingValue },
            onSelect = {
                PlayerSettingsRepository.setAudioOutputChannels(it)
                showDownmixChannelsDialog = false
            },
            onDismiss = { showDownmixChannelsDialog = false },
        )
    }

    if (showPreferredAudioDialog) {
        val originalHint = stringResource(Res.string.settings_playback_option_original_hint)
        LanguageSelectionDialog(
            title = stringResource(Res.string.settings_playback_preferred_audio_language),
            options = listOf(
                LanguageSelectionOption(AudioLanguageOption.DEFAULT, stringResource(Res.string.settings_playback_option_default)),
                LanguageSelectionOption(AudioLanguageOption.DEVICE, stringResource(Res.string.settings_playback_option_device_language)),
                LanguageSelectionOption(AudioLanguageOption.ORIGINAL, stringResource(Res.string.settings_playback_option_original), description = originalHint),
            ) + AvailableLanguageOptions.map { option ->
                LanguageSelectionOption(option.code, stringResource(option.labelRes))
            },
            selectedValue = settings.preferredAudioLanguage,
            onSelect = { value ->
                PlayerSettingsRepository.setPreferredAudioLanguage(value ?: AudioLanguageOption.DEVICE)
                showPreferredAudioDialog = false
            },
            onDismiss = { showPreferredAudioDialog = false },
        )
    }

    if (showSecondaryAudioDialog) {
        val originalHint = stringResource(Res.string.settings_playback_option_original_hint)
        LanguageSelectionDialog(
            title = stringResource(Res.string.settings_playback_secondary_audio_language),
            options = listOf(
                LanguageSelectionOption(null, stringResource(Res.string.settings_playback_option_none)),
                LanguageSelectionOption(AudioLanguageOption.ORIGINAL, stringResource(Res.string.settings_playback_option_original), description = originalHint),
            ) + AvailableLanguageOptions.map { option ->
                LanguageSelectionOption(option.code, stringResource(option.labelRes))
            },
            selectedValue = settings.secondaryPreferredAudioLanguage,
            onSelect = { value ->
                PlayerSettingsRepository.setSecondaryPreferredAudioLanguage(value)
                showSecondaryAudioDialog = false
            },
            onDismiss = { showSecondaryAudioDialog = false },
        )
    }

    if (showIosAudioOutputDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_ios_audio_output_dialog),
            options = IosAudioOutputMode.selectableEntries,
            selected = settings.iosAudioOutputMode,
            label = { it.label },
            description = {
                when (it) {
                    IosAudioOutputMode.Auto -> stringResource(Res.string.settings_playback_ios_audio_output_auto_desc)
                    IosAudioOutputMode.AvFoundation -> stringResource(Res.string.settings_playback_ios_audio_output_avfoundation_desc)
                    IosAudioOutputMode.AudioUnit -> stringResource(Res.string.settings_playback_ios_audio_output_audiounit_desc)
                }
            },
            onSelect = {
                PlayerSettingsRepository.setIosAudioOutputMode(it)
                showIosAudioOutputDialog = false
            },
            onDismiss = { showIosAudioOutputDialog = false },
        )
    }
}

@Composable
private fun nightModeStrengthLabel(mode: NightMode): String = stringResource(
    when (mode) {
        NightMode.OFF -> Res.string.settings_playback_night_mode_off
        NightMode.LIGHT -> Res.string.settings_playback_night_mode_light
        NightMode.MEDIUM -> Res.string.settings_playback_night_mode_medium
        NightMode.STRONG -> Res.string.settings_playback_night_mode_strong
    },
)
