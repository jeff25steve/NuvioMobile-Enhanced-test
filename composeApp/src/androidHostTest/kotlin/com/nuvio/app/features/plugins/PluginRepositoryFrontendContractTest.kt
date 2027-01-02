package com.nuvio.app.features.plugins

import com.nuvio.app.core.build.AppFeaturePolicy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PluginRepositoryFrontendContractTest {
    @Test
    fun frontendKeepsOneFlowAndDisabledRoleCannotEnablePlugins() = runTest {
        val state = PluginRepositoryFrontend.uiState
        assertSame(state, PluginRepositoryFrontend.uiState)
        if (!AppFeaturePolicy.pluginsEnabled) {
            assertFalse(state.value.pluginsEnabled)
            PluginRepositoryFrontend.setPluginsEnabled(true)
            assertFalse(state.value.pluginsEnabled)
            assertTrue(PluginRepositoryFrontend.getEnabledScrapersForType("movie").isEmpty())
            assertTrue(PluginRepositoryFrontend.testScraper("fixture").isFailure)
            assertSame(state, PluginRepositoryFrontend.uiState)
        }
    }
}
