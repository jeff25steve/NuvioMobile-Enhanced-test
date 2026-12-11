package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.features.plugins.PluginProviderTestNavigator
import com.nuvio.app.features.plugins.PluginProviderTestPage
import com.nuvio.app.features.plugins.PluginsSettingsPageContent
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.plugin_test_open_desc
import nuvio.composeapp.generated.resources.plugin_test_title
import org.jetbrains.compose.resources.stringResource

internal actual fun LazyListScope.pluginsSettingsContent() {
    item {
        PluginsSettingsPageContent(modifier = Modifier.fillMaxWidth())
    }
    item {
        NuvioSurfaceCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.plugin_test_open_desc))
                NuvioPrimaryButton(
                    text = stringResource(Res.string.plugin_test_title),
                    onClick = { PluginProviderTestNavigator.open() },
                )
            }
        }
    }
}

@Composable
internal actual fun PluginProviderTestScreen(
    onBack: () -> Unit,
    initialScraperId: String?,
) {
    PluginProviderTestPage(onBack = onBack, initialScraperId = initialScraperId)
}
