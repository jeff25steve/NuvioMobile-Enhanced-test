package com.nuvio.app.features.addons

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AddonRawRequestAdmissionHostTest {
    @Test
    fun deniedAdmissionStopsActualAndroidRawTransportBeforeExecute() = runBlocking {
        AddonHttpClientProvider.initialize(ApplicationProvider.getApplicationContext<Application>())
        var checks = 0
        val error = assertFailsWith<IllegalStateException> {
            httpRequestRaw(
                method = "GET",
                url = "http://127.0.0.1:1/meta/person/tmdb%3A1.json",
                headers = emptyMap(),
                body = "",
                followRedirects = false,
                admitBeforeExecute = { checks++; false },
            )
        }
        assertEquals("Addon request owner changed", error.message)
        assertEquals(1, checks)
    }
}
