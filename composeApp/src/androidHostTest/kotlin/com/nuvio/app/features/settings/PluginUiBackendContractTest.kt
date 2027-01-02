package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import com.nuvio.app.core.build.AppFeaturePolicy
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

class PluginUiBackendContractTest {
    @Test
    fun selectedRoleRegistersOnlyItsExistingLazyItem() {
        val calls = mutableListOf<String>()
        val scope = Proxy.newProxyInstance(
            LazyListScope::class.java.classLoader,
            arrayOf(LazyListScope::class.java),
        ) { _, method, _ ->
            calls += method.name
            null
        } as LazyListScope
        scope.pluginsSettingsContent()
        assertEquals(if (AppFeaturePolicy.pluginsEnabled) listOf("item") else emptyList(), calls)
    }
}
