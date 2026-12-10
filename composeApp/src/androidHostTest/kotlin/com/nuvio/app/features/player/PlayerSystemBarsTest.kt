package com.nuvio.app.features.player

import android.app.Application
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
@Suppress("DEPRECATION")
class PlayerSystemBarsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun playbackHidesSystemBarsAgainWhenWindowFocusReturnsAndStopsAfterDisposal() {
        val window = compose.activity.window
        val decor = window.decorView
        val controller = WindowCompat.getInsetsController(window, decor)
        val previousBehavior = controller.systemBarsBehavior
        val playerVisible = mutableStateOf(true)
        compose.setContent {
            if (playerVisible.value) HidePlayerSystemBars()
        }

        compose.runOnIdle {
            assertTrue(decor.systemBarsAreHidden())

            decor.dispatchWindowFocus(false)
            WindowCompat.getInsetsController(window, decor).show(WindowInsetsCompat.Type.systemBars())
            assertFalse(decor.systemBarsAreHidden())

            decor.dispatchWindowFocus(true)
            assertTrue(decor.systemBarsAreHidden())
            assertEquals(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
                controller.systemBarsBehavior,
            )
            playerVisible.value = false
        }

        compose.runOnIdle {
            assertFalse(decor.systemBarsAreHidden())
            assertEquals(previousBehavior, controller.systemBarsBehavior)
            decor.dispatchWindowFocus(true)
            assertFalse(decor.systemBarsAreHidden())
        }
    }

    private fun View.systemBarsAreHidden(): Boolean {
        val requiredFlags = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        return (systemUiVisibility and requiredFlags) == requiredFlags
    }

    private fun View.dispatchWindowFocus(focused: Boolean) {
        val observer = viewTreeObserver
        check(observer.isAlive)
        ReflectionHelpers.callInstanceMethod<Unit>(
            observer,
            "dispatchOnWindowFocusChange",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, focused),
        )
    }
}
