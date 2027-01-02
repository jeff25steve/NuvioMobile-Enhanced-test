package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nuvio.app.features.plugins.PluginProviderTestPage
import com.nuvio.app.features.plugins.PluginsSettingsPageContent

internal object FullPluginUiBackend : PluginUiBackend {
    override fun settingsContent(scope: LazyListScope) {
        scope.item {
            PluginsSettingsPageContent(
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    @Composable
    override fun providerTestScreen(onBack: () -> Unit, initialScraperId: String?) {
        PluginProviderTestPage(
            onBack = onBack,
            initialScraperId = initialScraperId,
        )
    }
}
