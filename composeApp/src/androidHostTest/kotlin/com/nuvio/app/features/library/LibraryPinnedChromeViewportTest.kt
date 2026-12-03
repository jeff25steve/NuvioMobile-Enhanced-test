package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryPinnedChromeViewportTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun contentReceivesActualChromeHeightOnItsFirstComposition() {
        var receivedInset: Dp? = null

        compose.setContent {
            LibraryPinnedChromeViewport(
                modifier = Modifier.width(320.dp).height(480.dp),
                chrome = {
                    Box(Modifier.fillMaxWidth().height(132.dp))
                },
                content = { topInset, _ ->
                    receivedInset = topInset
                    Box(Modifier.fillMaxSize())
                },
            )
        }

        compose.runOnIdle {
            assertEquals(132.dp, receivedInset)
        }
    }

    @Test
    fun contentInsetTracksDisclosureHeightWithoutAStateMeasurementRoundTrip() {
        val chromeHeight = mutableStateOf(112.dp)
        val receivedInsets = mutableListOf<Dp>()

        compose.setContent {
            LibraryPinnedChromeViewport(
                modifier = Modifier.width(320.dp).height(480.dp),
                chrome = {
                    Box(Modifier.fillMaxWidth().height(chromeHeight.value))
                },
                content = { topInset, _ ->
                    SideEffect { receivedInsets += topInset }
                    Box(Modifier.fillMaxSize())
                },
            )
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(112.dp, receivedInsets.last())
            chromeHeight.value = 168.dp
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(168.dp, receivedInsets.last())
        }
    }
}
