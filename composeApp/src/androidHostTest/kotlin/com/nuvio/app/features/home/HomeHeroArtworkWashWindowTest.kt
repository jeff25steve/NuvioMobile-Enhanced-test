package com.nuvio.app.features.home

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.ArtworkDominantColorCache
import com.nuvio.app.core.ui.DynamicArtworkBackground
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundColor
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeHeroArtworkWashWindowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun scrollDisposalRetainsCurrentWashButNoHeroWindowRejectsOldCallbacks() {
        var realHeroPresent by mutableStateOf(true)
        var published: String? = null
        var callback: ((String?) -> Unit)? = null
        var detached = 0

        compose.setContent {
            // This is the actual production owner, outside the lazy hero item.
            val window = rememberHomeHeroArtworkWashWindow(realHeroPresent)
            val current = window.artworkUrl
            SideEffect { published = current }

            LazyColumn(Modifier.size(200.dp).testTag("wash-lazy")) {
                if (realHeroPresent) {
                    item(key = "hero") {
                        val update = remember(window) { window::publish }
                        SideEffect { callback = update }
                        DisposableEffect(window) {
                            onDispose { detached++ }
                        }
                        Box(Modifier.height(120.dp))
                    }
                }
                items(20) { Box(Modifier.height(100.dp)) }
            }
        }

        lateinit var oldCallback: (String?) -> Unit
        compose.runOnIdle {
            oldCallback = checkNotNull(callback)
            oldCallback("local-current-artwork")
        }
        compose.runOnIdle { assertEquals("local-current-artwork", published) }

        // Real lazy scrolling destroys the hero item, but not its availability window.
        compose.onNodeWithTag("wash-lazy").performScrollToIndex(15)
        compose.runOnIdle {
            assertTrue(detached > 0, "The lazy hero item must actually leave composition")
            assertEquals("local-current-artwork", published)
        }
        compose.onNodeWithTag("wash-lazy").performScrollToIndex(0)
        compose.runOnIdle {
            assertEquals("local-current-artwork", published)
            realHeroPresent = false
        }
        compose.runOnIdle {
            assertNull(published)
            oldCallback("late-outgoing-artwork")
        }
        compose.runOnIdle {
            assertNull(published)
            realHeroPresent = true
        }
        compose.runOnIdle {
            assertNull(published, "Reenable starts without a prior artwork identity")
        }
        // LazyList may retain its previous first visible key when the hero is inserted.
        compose.onNodeWithTag("wash-lazy").performScrollToIndex(0)
        lateinit var newCallback: (String?) -> Unit
        compose.runOnIdle {
            assertNull(published)
            newCallback = checkNotNull(callback)
            assertNotSame(oldCallback, newCallback)
            oldCallback("late-outgoing-artwork")
        }
        compose.runOnIdle {
            assertNull(published)
            newCallback("new-current-artwork")
        }
        compose.runOnIdle {
            assertEquals("new-current-artwork", published)
            oldCallback(null)
        }
        compose.runOnIdle { assertEquals("new-current-artwork", published) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun actualLocalArtworkWashClearsAndCannotBeRevivedByAnOldWindow() {
        val context = RuntimeEnvironment.getApplication()
        val artwork = File.createTempFile("hero-wash-visual-", ".png", context.cacheDir)
        try {
            val image = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            try {
                // Bright saturated local art, no fake cache/palette value and no network.
                // Warm gold is outside the pinned Palette's default red-I-line exclusion.
                image.eraseColor(android.graphics.Color.rgb(204, 180, 48))
                artwork.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                image.recycle()
            }
            val url = Uri.fromFile(artwork).toString()
            val base = Color(0xFF121212)
            val observed = AtomicReference(base)
            var realHeroPresent by mutableStateOf(true)
            var callback: ((String?) -> Unit)? = null
            ThemeSettingsStorage.initialize(context)
            ThemeSettingsRepository.ensureLoaded()
            val previous = ThemeSettingsRepository.dynamicArtworkBackgroundEnabled.value
            try {
                ThemeSettingsRepository.setDynamicArtworkBackground(true)
                compose.setContent {
                    MaterialTheme(colorScheme = darkColorScheme(background = base)) {
                        val window = rememberHomeHeroArtworkWashWindow(realHeroPresent)
                        val update = remember(window) { window::publish }
                        SideEffect { callback = update }
                        Box(Modifier.size(200.dp).testTag("wash-visual")) {
                            DynamicArtworkBackground(artworkUrl = window.artworkUrl) {
                                val color = LocalDynamicArtworkBackgroundColor.current?.value ?: base
                                SideEffect { observed.set(color) }
                            }
                        }
                    }
                }

                lateinit var outgoing: (String?) -> Unit
                compose.runOnIdle {
                    outgoing = checkNotNull(callback)
                    outgoing(url)
                }
                // Observe the actual cache on the UI thread (its get updates LRU order).
                // One bounded wait covers both extraction and the existing wash animation.
                var paletteColor: Color? = null
                try {
                    compose.waitUntil(timeoutMillis = 10_000) {
                        if (paletteColor == null) {
                            paletteColor = compose.runOnIdle { ArtworkDominantColorCache.get(url) }
                            paletteColor?.let { actual ->
                                assertTrue(actual != Color.Transparent, "The real local artwork yielded no tint")
                                assertTrue(actual.red > base.red + 0.15f, "The extracted palette lacks the expected red component: $actual")
                            }
                        }
                        paletteColor != null && observed.get().red > base.red + 0.15f
                    }
                } catch (failure: Throwable) {
                    // Preserve failure and its actual visual/cache state; never retry or seed it.
                    runCatching {
                        compose.runOnIdle {
                            println("HERO-WASH failure: enabled=${ThemeSettingsRepository.dynamicArtworkBackgroundEnabled.value}, cached=${ArtworkDominantColorCache.get(url)}, observed=${observed.get()}")
                        }
                    }.exceptionOrNull()?.let(failure::addSuppressed)
                    runCatching { captureWashPixel("failed-before-clear") }
                        .exceptionOrNull()?.let(failure::addSuppressed)
                    throw failure
                }
                compose.waitForIdle()
                val active = captureWashPixel("active")
                assertTrue(android.graphics.Color.red(active) > android.graphics.Color.red(base.toArgb()) + 38)

                compose.runOnIdle { realHeroPresent = false }
                compose.waitForIdle()
                assertEquals(base.toArgb(), captureWashPixel("no-hero"))
                compose.runOnIdle { realHeroPresent = true }
                compose.runOnIdle { outgoing(url) }
                compose.waitForIdle()
                assertEquals(base.toArgb(), captureWashPixel("reenabled-stale-callback-rejected"))

                compose.runOnIdle { checkNotNull(callback)(url) }
                compose.waitForIdle()
                // The same real local artwork is now current; the production
                // palette cache reuses its result rather than another test load.
                assertEquals(active, captureWashPixel("new-current"))
            } finally {
                ThemeSettingsRepository.setDynamicArtworkBackground(previous)
            }
        } finally {
            artwork.delete()
        }
    }

    private fun captureWashPixel(name: String): Int {
        val bitmap = compose.onNodeWithTag("wash-visual").captureToImage().asAndroidBitmap()
        try {
            if (System.getenv("GITHUB_ACTIONS") == "true") {
                val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
                val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
                check(dir.mkdirs() || dir.isDirectory)
                File(dir, "home-hero-wash-$name.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        } finally {
            bitmap.recycle()
        }
    }
}
