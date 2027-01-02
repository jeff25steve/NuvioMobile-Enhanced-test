package com.nuvio.app.core.build

import com.nuvio.app.features.addons.NuvioClientIdentity
import com.nuvio.app.features.simkl.simklAppVersion
import com.nuvio.app.features.usenet.NUVIO_USER_AGENT
import kotlin.test.Test
import kotlin.test.assertEquals

class AppVersionConfigTest {
    @Test
    fun sharedVersionCallersKeepTheirExistingSemantics() {
        val name = AppVersionConfig.VERSION_NAME
        val code = AppVersionConfig.VERSION_CODE
        val effectiveName = name.ifBlank { "dev" }
        assertEquals("Nuvio/$effectiveName", NuvioClientIdentity.userAgent)
        assertEquals("Nuvio/$effectiveName", NUVIO_USER_AGENT)
        assertEquals(effectiveName, simklAppVersion)
        val explicit = mapOf("user-agent" to "explicit")
        assertEquals(explicit, NuvioClientIdentity.withDefaultUserAgent(explicit))
        assertEquals(
            mapOf("User-Agent" to "Nuvio/$effectiveName"),
            NuvioClientIdentity.withDefaultUserAgent(emptyMap()),
        )
        repeat(3) {
            assertEquals(name, AppVersionConfig.VERSION_NAME)
            assertEquals(code, AppVersionConfig.VERSION_CODE)
        }
    }
}
