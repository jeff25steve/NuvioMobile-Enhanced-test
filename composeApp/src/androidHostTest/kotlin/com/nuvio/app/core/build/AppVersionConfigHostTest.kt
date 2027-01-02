package com.nuvio.app.core.build

import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionConfigHostTest {
    @Test
    fun runtimeBackendMatchesSelectedBuildVersion() {
        val expectedName = checkNotNull(System.getProperty("nuvio.test.appVersionName"))
        val expectedCode = checkNotNull(System.getProperty("nuvio.test.appVersionCode")).toInt()
        assertEquals(expectedName, AppVersionConfig.VERSION_NAME)
        assertEquals(expectedCode, AppVersionConfig.VERSION_CODE)
    }
}
