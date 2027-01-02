package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

/** Distribution-owned plugin UI entry points. Keep the existing lazy scope and Compose ABI. */
internal interface PluginUiBackend {
    fun settingsContent(scope: LazyListScope)

    @Composable
    fun providerTestScreen(onBack: () -> Unit, initialScraperId: String?)
}
