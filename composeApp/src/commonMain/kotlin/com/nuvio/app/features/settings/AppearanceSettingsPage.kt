package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import nuvio.composeapp.generated.resources.settings_liquid_glass_customize_description
import nuvio.composeapp.generated.resources.settings_liquid_glass_customize
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background_clear
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background_choose
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background_saving
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background_error
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background_preview
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background_description
import nuvio.composeapp.generated.resources.settings_appearance_custom_settings_background
import kotlinx.coroutines.CancellationException
import com.nuvio.app.features.profiles.ProfileRepository
import coil3.request.ImageRequest
import coil3.request.CachePolicy
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.labelRes
import com.nuvio.app.isIos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.shouldExposeLiquidGlassSettings
import nuvio.composeapp.generated.resources.settings_appearance_liquid_glass_effects
import nuvio.composeapp.generated.resources.settings_appearance_liquid_glass_effects_description
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cd_selected
import nuvio.composeapp.generated.resources.settings_appearance_amoled_black
import nuvio.composeapp.generated.resources.settings_appearance_amoled_description
import nuvio.composeapp.generated.resources.settings_appearance_app_icon
import nuvio.composeapp.generated.resources.settings_appearance_app_language
import nuvio.composeapp.generated.resources.settings_appearance_app_language_restart_message
import nuvio.composeapp.generated.resources.settings_appearance_app_language_restart_title
import nuvio.composeapp.generated.resources.settings_appearance_app_language_sheet_title
import nuvio.composeapp.generated.resources.settings_appearance_section_display
import nuvio.composeapp.generated.resources.settings_appearance_section_theme
import nuvio.composeapp.generated.resources.settings_appearance_skip_startup_animation
import nuvio.composeapp.generated.resources.settings_appearance_skip_startup_animation_description
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.appearanceSettingsContent(
    isTablet: Boolean,
    selectedTheme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit,
    amoledEnabled: Boolean,
    onAmoledToggle: (Boolean) -> Unit,
    appIconState: AppIconSettingsState,
    onAppIconSelected: (AppIconOption) -> Unit,
    onAppIconFailureDismissed: () -> Unit,
    selectedAppLanguage: AppLanguage,
    onAppLanguageSelected: (AppLanguage) -> Unit,
    highlightedSearchAnchorKey: String? = null,
) {
    item {
        SettingsSection(
            title = stringResource(Res.string.settings_appearance_section_theme),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSearchAnchorContainer(
                    searchAnchorKey = "theme",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                ) { anchorModifier ->
                    Box(modifier = anchorModifier.fillMaxWidth()) {
                        AppearanceThemeSelector(
                            isTablet = isTablet,
                            selectedTheme = selectedTheme,
                            onThemeSelected = onThemeSelected,
                        )
                    }
                }
            }
        }
    }
    item {
        var showLanguageSheet by remember { mutableStateOf(false) }
        var showLanguageRestartDialog by remember { mutableStateOf(false) }
        val layoutDirection = LocalLayoutDirection.current
        var showLiquidGlassSurfacesSheet by remember { mutableStateOf(false) }
        val customSettingsBackgroundImageUri by remember {
            ThemeSettingsRepository.ensureLoaded()
            ThemeSettingsRepository.customSettingsBackgroundImageUri
        }.collectAsStateWithLifecycle()
        val customSettingsBackgroundImageRevision by remember {
            ThemeSettingsRepository.customSettingsBackgroundImageRevision
        }.collectAsStateWithLifecycle()
        val settingsBackgroundImageContext = LocalPlatformContext.current
        val settingsBackgroundImageRequest = remember(
            customSettingsBackgroundImageUri,
            customSettingsBackgroundImageRevision,
            settingsBackgroundImageContext,
        ) {
            customSettingsBackgroundImageUri?.takeIf { isLocalBackgroundImageUri(it) }?.let { imageUri ->
                ImageRequest.Builder(settingsBackgroundImageContext)
                    .data(imageUri)
                    .memoryCacheKey("$imageUri#settings-background-$customSettingsBackgroundImageRevision")
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
        }
        var isSavingSettingsBackground by remember { mutableStateOf(false) }
        var settingsBackgroundImageError by remember { mutableStateOf(false) }
        val settingsBackgroundScope = rememberCoroutineScope()
        val settingsBackgroundImagePicker = rememberSettingsBackgroundImagePicker(
            onImageSelected = { bytes ->
                val targetProfileId = ProfileRepository.activeProfileId
                settingsBackgroundImageError = false
                isSavingSettingsBackground = true
                settingsBackgroundScope.launch {
                    val saved = try {
                        ThemeSettingsRepository.saveCustomSettingsBackgroundImageForStudio(bytes, targetProfileId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    isSavingSettingsBackground = false
                    if (ProfileRepository.activeProfileId == targetProfileId) {
                        settingsBackgroundImageError = !saved
                    }
                }
            },
            onError = { settingsBackgroundImageError = true },
        )
        var showAppIconPicker by remember { mutableStateOf(false) }
        val liquidGlassEffectsEnabled by ThemeSettingsRepository.liquidGlassEffectsEnabled.collectAsStateWithLifecycle()
        val skipStartupAnimation by remember {
            ThemeSettingsRepository.ensureLoaded()
            ThemeSettingsRepository.skipStartupAnimation
        }.collectAsStateWithLifecycle()
        SettingsSection(
            title = stringResource(Res.string.settings_appearance_section_display),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_appearance_amoled_black),
                    description = stringResource(Res.string.settings_appearance_amoled_description),
                    checked = amoledEnabled,
                    isTablet = isTablet,
                    searchAnchorKey = "amoled",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    onCheckedChange = onAmoledToggle,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_appearance_skip_startup_animation),
                    description = stringResource(Res.string.settings_appearance_skip_startup_animation_description),
                    checked = skipStartupAnimation,
                    isTablet = isTablet,
                    searchAnchorKey = "skip-startup-animation",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    onCheckedChange = ThemeSettingsRepository::setSkipStartupAnimation,
                )
                if (shouldExposeLiquidGlassSettings(isLiquidGlassAvailable(), isNativeLiquidGlassControlsAvailable())) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSearchAnchorContainer(
                        searchAnchorKey = "liquid-glass-effects",
                        highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    ) { anchorModifier ->
                        Box(modifier = anchorModifier.fillMaxWidth()) {
                            LiquidGlassSettingsSwitchRow(
                                title = stringResource(Res.string.settings_appearance_liquid_glass_effects),
                                description = stringResource(Res.string.settings_appearance_liquid_glass_effects_description),
                                checked = liquidGlassEffectsEnabled,
                                isTablet = isTablet,
                                onCheckedChange = ThemeSettingsRepository::setLiquidGlassEffectsEnabled,
                            )
                        }
                    }
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSearchAnchorContainer(
                        searchAnchorKey = "liquid-glass-customize",
                        highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    ) { anchorModifier ->
                        Box(modifier = anchorModifier.fillMaxWidth()) {
                            SettingsNavigationRow(
                                title = stringResource(Res.string.settings_liquid_glass_customize),
                                description = stringResource(Res.string.settings_liquid_glass_customize_description),
                                isTablet = isTablet,
                                onClick = { showLiquidGlassSurfacesSheet = true },
                            )
                        }
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_appearance_app_icon),
                    description = stringResource(appIconState.selected.labelResource),
                    enabled = appIconState.pending == null,
                    isTablet = isTablet,
                    searchAnchorKey = "app-icon",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    trailingContent = {
                        AppIconThumbnail(
                            icon = appIconState.selected,
                            modifier = Modifier.size(if (isTablet) 44.dp else 40.dp),
                            cornerRadius = if (isTablet) 11.dp else 10.dp,
                        )
                    },
                    onClick = {
                        onAppIconFailureDismissed()
                        showAppIconPicker = true
                    },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_appearance_app_language),
                    description = stringResource(selectedAppLanguage.labelRes),
                    isTablet = isTablet,
                    searchAnchorKey = "app-language",
                    highlightedSearchAnchorKey = highlightedSearchAnchorKey,
                    onClick = { showLanguageSheet = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                AppFontSettingsRow(isTablet = isTablet)
            }
        }

        if (showLanguageSheet) {
            AppearanceLanguageBottomSheet(
                selectedLanguage = selectedAppLanguage,
                onLanguageSelected = {
                    onAppLanguageSelected(it)
                    showLanguageSheet = false
                    val newLayoutDirection = if (it.isRightToLeft()) LayoutDirection.Rtl else LayoutDirection.Ltr
                    if (isIos && newLayoutDirection != layoutDirection) showLanguageRestartDialog = true
                },
                onDismiss = { showLanguageSheet = false },
            )
        }

        NuvioStatusModal(
            title = stringResource(Res.string.settings_appearance_app_language_restart_title),
            message = stringResource(Res.string.settings_appearance_app_language_restart_message),
            isVisible = showLanguageRestartDialog,
            onConfirm = { showLanguageRestartDialog = false },
        )

        if (showAppIconPicker) {
            AppIconPicker(
                isTablet = isTablet,
                state = appIconState,
                onSelected = onAppIconSelected,
                onDismiss = {
                    onAppIconFailureDismissed()
                    showAppIconPicker = false
                },
            )
        }

        if (showLiquidGlassSurfacesSheet) {
            val linkedEditorOwner = remember {
                ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId)
            }
            val linkedEditorAlive = remember { mutableStateOf(false) }
            DisposableEffect(Unit) {
                linkedEditorAlive.value = true
                onDispose { linkedEditorAlive.value = false }
            }
            LiquidGlassSurfaceSettingsDrafts { surfaceSettings ->
                LiquidGlassSurfacesSettingsSheet(
                    isTablet = isTablet,
                    settings = surfaceSettings,
                    onSurfaceChanged = ThemeSettingsRepository::updateLiquidGlassSurfaceOverrides,
                    onLinkedSurfacesChanged = { updates ->
                        showLiquidGlassSurfacesSheet && linkedEditorAlive.value &&
                            ThemeSettingsRepository.updateLinkedLiquidGlassSurfaceOverrides(linkedEditorOwner, updates)
                    },
                    onSave = ThemeSettingsRepository::saveLiquidGlassSurfaceSettings,
                    onDismiss = { showLiquidGlassSurfacesSheet = false },
                )
            }
        }
    }
}

private data class AppLanguageSheetOption(
    val language: AppLanguage,
    val labelRes: StringResource,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceLanguageBottomSheet(
    selectedLanguage: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val options = remember {
        AppLanguage.entries.map { language ->
            AppLanguageSheetOption(
                language = language,
                labelRes = language.labelRes,
            )
        }
    }

    NuvioModalBottomSheet(
        onDismissRequest = {
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            }
        },
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
        ) {
            item {
                Text(
                    text = stringResource(Res.string.settings_appearance_app_language_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }

            items(options) { option ->
                NuvioBottomSheetActionRow(
                    title = stringResource(option.labelRes),
                    selected = option.language == selectedLanguage,
                    onClick = {
                        onLanguageSelected(option.language)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                    trailingContent = {
                        if (option.language == selectedLanguage) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = stringResource(Res.string.cd_selected),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            }
        }
    }
}
