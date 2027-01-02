package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

internal actual fun LazyListScope.pluginsSettingsContent() =
    FullPluginUiBackend.settingsContent(this)

@Composable
internal actual fun PluginProviderTestScreen(onBack: () -> Unit, initialScraperId: String?) =
    FullPluginUiBackend.providerTestScreen(onBack, initialScraperId)
