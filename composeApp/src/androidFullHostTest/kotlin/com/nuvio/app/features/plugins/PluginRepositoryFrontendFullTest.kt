package com.nuvio.app.features.plugins

import kotlin.test.Test
import kotlin.test.assertSame

class PluginRepositoryFrontendFullTest {
    @Test
    fun frontendExposesExactExistingFullRepositoryFlow() {
        assertSame(PluginRepository.uiState, PluginRepositoryFrontend.uiState)
    }
}
