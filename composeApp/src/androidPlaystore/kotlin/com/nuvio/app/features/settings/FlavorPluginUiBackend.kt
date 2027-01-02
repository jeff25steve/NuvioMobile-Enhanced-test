package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

internal object FlavorPluginUiBackend : PluginUiBackend {
    override fun settingsContent(scope: LazyListScope) = Unit

    @Composable
    override fun providerTestScreen(onBack: () -> Unit, initialScraperId: String?) = Unit
}
