@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.ui.SubtitleView
import com.nuvio.app.R
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class SidecarViewRebindTest {
    @Test
    fun replacementViewReceivesCurrentIdenticalCueAndGenerationExactlyOnce() {
        withPreparedSidecar { controller, fixture ->
            val old = fixture.currentView
            val replacement = SubtitleView(RuntimeEnvironment.getApplication())
            val before = fixture.deliveries.size
            controller.bindSubtitleView(null)
            controller.bindSubtitleView(replacement)
            assertEquals(fixture.generation, replacement.getTag(R.id.player_view_sidecar_generation_tag))
            assertEquals(listOf("first"), fixture.deliveries.last())
            assertEquals(1, fixture.deliveries.drop(before).count { it == listOf("first") })
            val after = fixture.deliveries.size
            controller.bindSubtitleView(replacement)
            assertEquals(after, fixture.deliveries.size)
            // Reattaching the very same view after a real detach is also a new binding.
            controller.bindSubtitleView(null)
            controller.bindSubtitleView(old)
            assertEquals(fixture.generation, old.getTag(R.id.player_view_sidecar_generation_tag))
            assertEquals(listOf("first"), fixture.deliveries.last())
            assertEquals(1, fixture.deliveries.drop(after).count { it == listOf("first") })
        }
    }

    @Test
    fun queuedCueForRetiredViewCannotReplaceNewViewCurrentCue() {
        withPreparedSidecar { controller, fixture ->
            fixture.positionMs.set(6_000L)
            val failure = AtomicReference<Throwable?>()
            val oldRender = Thread {
                runCatching { controller.renderSidecarCuesAtCurrentPosition() }
                    .onFailure { failure.set(it) }
            }
            oldRender.start()
            oldRender.join(5_000L)
            assertTrue(!oldRender.isAlive)
            assertNull(failure.get())

            // The old render queued "second" on Main, but the new view is
            // attached after playback has sought back to "first".
            fixture.positionMs.set(1_000L)
            val replacement = SubtitleView(RuntimeEnvironment.getApplication())
            controller.bindSubtitleView(replacement)
            assertEquals(fixture.generation, replacement.getTag(R.id.player_view_sidecar_generation_tag))
            assertEquals(listOf("first"), fixture.deliveries.last())
            val beforeIdle = fixture.deliveries.size
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(beforeIdle, fixture.deliveries.size)
            assertEquals(listOf("first"), fixture.deliveries.last())
        }
    }

    private data class Fixture(
        val currentView: SubtitleView,
        val generation: Long,
        val positionMs: AtomicLong,
        val deliveries: MutableList<List<String>>,
    )

    private fun withPreparedSidecar(block: (SidecarSubtitleController, Fixture) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val position = AtomicLong(1_000L)
        val deliveries = mutableListOf<List<String>>()
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentPosition" -> position.get()
                else -> error("Unexpected player interaction: ${method.name}")
            }
        } as Player
        val controller = SidecarSubtitleController(scope, { player }, presentCues = {
            deliveries += it.map { cue -> cue.text?.toString().orEmpty() }
            it
        })
        try {
            val url = "https://example.invalid/synthetic.srt"
            val view = SubtitleView(RuntimeEnvironment.getApplication())
            controller.bindSubtitleView(view)
            // No external request. The ordinary attach stays pending while we
            // commit already prepared synthetic cues for this exact generation.
            assertTrue(controller.startSidecarAddonSubtitle(url, rawBodyLoader = { awaitCancellation() }))
            val generation = assertNotNull(controller.currentGenerationFor(url))
            val cues = listOf(
                CuesWithTiming(listOf(Cue.Builder().setText("first").build()), 0L, 5_000_000L),
                CuesWithTiming(listOf(Cue.Builder().setText("second").build()), 5_000_000L, 5_000_000L),
            )
            assertTrue(controller.commitPreparedSidecarSubtitle(url, url, cues, generation))
            assertEquals(generation, view.getTag(R.id.player_view_sidecar_generation_tag))
            assertEquals(listOf("first"), deliveries.last())
            block(controller, Fixture(view, generation, position, deliveries))
        } finally {
            controller.stopSidecarAddonSubtitle()
            controller.bindSubtitleView(null)
            scope.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
