package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

private val pluginUiBackend: PluginUiBackend = FlavorPluginUiBackend

internal actual fun LazyListScope.pluginsSettingsContent() =
    pluginUiBackend.settingsContent(this)

@Composable
internal actual fun PluginProviderTestScreen(onBack: () -> Unit, initialScraperId: String?) =
    pluginUiBackend.providerTestScreen(onBack, initialScraperId)
