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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
class SidecarRemoteTransportTest {
    @Test
    fun failedRemoteSelectionClearsPreviousCueImmediatelyAndDoesNotMislabelIt() = withPreparedSidecar { fixture ->
        val url = "https://example.invalid/failed.srt"
        val body = fixture.prepare(url)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(url))
        fixture.assertSelectedAndCleared(url)
        body.completeExceptionally(RemoteSubtitleReadException(RemoteSubtitleFailure.HTTP_STATUS, 404))
        awaitMain { fixture.controller.activeSidecarSubtitleKey == null }
        fixture.assertNoActiveCue()
    }

    @Test
    fun rapidReplacementRejectsRetiredCueAndOnlyCurrentParsedCueCanRender() = withPreparedSidecar { fixture ->
        val one = "https://example.invalid/first.srt"
        val two = "https://example.invalid/current.srt"
        val first = fixture.prepare(one)
        val current = fixture.prepare(two)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(one))
        fixture.assertSelectedAndCleared(one)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(two))
        fixture.assertSelectedAndCleared(two)
        first.complete(srt("retired"))
        shadowOf(Looper.getMainLooper()).idle()
        fixture.assertSelectedAndCleared(two)

        current.complete(srt("new verified cue"))
        awaitMain { fixture.deliveries.lastOrNull() == listOf("new verified cue") }
        assertEquals(two, fixture.controller.activeSidecarSubtitleKey)
        assertNotNull(fixture.controller.currentGenerationFor(two))
        assertNull(fixture.controller.currentGenerationFor(fixture.oldUrl))
        assertTrue(fixture.deliveries.none { it == listOf("retired") })
    }

    @Test
    fun ownerRevocationDuringRemoteLoadClearsOnlyTheCurrentGeneration() = withPreparedSidecar { fixture ->
        val url = "https://example.invalid/revoked.srt"
        val body = fixture.prepare(url)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(url))
        fixture.assertSelectedAndCleared(url)
        fixture.owner.set(false)
        body.complete(srt("not admitted"))
        awaitMain { fixture.controller.activeSidecarSubtitleKey == null }
        fixture.assertNoActiveCue()
        assertTrue(fixture.deliveries.none { it == listOf("not admitted") })
    }

    @Test
    fun explicitClearCancelsRemoteLoadBeforeAnyLateCue() = withPreparedSidecar { fixture ->
        val url = "https://example.invalid/clear.srt"
        val body = fixture.prepare(url)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(url))
        fixture.controller.stopSidecarAddonSubtitle()
        body.complete(srt("late after clear"))
        shadowOf(Looper.getMainLooper()).idle()
        fixture.assertNoActiveCue()
        assertTrue(fixture.deliveries.none { it == listOf("late after clear") })
    }

    @Test
    fun malformedRemoteBodyDoesNotRestoreThePreviousSubtitleUnderTheNewChoice() = withPreparedSidecar { fixture ->
        val url = "https://example.invalid/malformed.srt"
        val body = fixture.prepare(url)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(url))
        fixture.assertSelectedAndCleared(url)
        body.complete("not a subtitle fixture")
        awaitMain { fixture.controller.activeSidecarSubtitleKey == null }
        fixture.assertNoActiveCue()
    }

    @Test
    fun revokedCommittedRemoteCueClearsBeforeExplicitRenderCanProjectItAgain() = withPreparedSidecar { fixture ->
        val url = "https://example.invalid/committed-remote.srt"
        val body = fixture.prepare(url)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(url))
        body.complete(srt("remote committed"))
        awaitMain { fixture.deliveries.lastOrNull() == listOf("remote committed") }
        val count = fixture.deliveries.size
        fixture.owner.set(false)
        fixture.controller.renderSidecarCuesAtCurrentPosition() // no polling/looper tick first
        fixture.assertNoActiveCue()
        assertTrue(fixture.deliveries.drop(count).none { it == listOf("remote committed") })
    }

    @Test
    fun revokedCommittedRemoteCueCannotRebindToReplacementView() = withPreparedSidecar { fixture ->
        val url = "https://example.invalid/rebind-remote.srt"
        val body = fixture.prepare(url)
        assertTrue(fixture.controller.startSidecarAddonSubtitle(url))
        body.complete(srt("remote before revoke"))
        awaitMain { fixture.deliveries.lastOrNull() == listOf("remote before revoke") }
        val count = fixture.deliveries.size
        fixture.owner.set(false)
        val replacement = SubtitleView(RuntimeEnvironment.getApplication())
        fixture.controller.bindSubtitleView(replacement)
        assertNull(fixture.controller.activeSidecarSubtitleKey)
        assertNull(replacement.getTag(R.id.player_view_sidecar_generation_tag))
        assertEquals(emptyList(), fixture.deliveries.last())
        assertTrue(fixture.deliveries.drop(count).none { it == listOf("remote before revoke") })
    }

    @Test
    fun externallyPreparedBodyRetainsItsEstablishedCallerOwnershipContract() = withPreparedSidecar { fixture ->
        fixture.owner.set(false)
        fixture.controller.renderSidecarCuesAtCurrentPosition()
        fixture.assertOldStillVisible()
    }

    private class Fixture(
        val controller: SidecarSubtitleController,
        val view: SubtitleView,
        val owner: AtomicBoolean,
        val oldUrl: String,
        val oldGeneration: Long,
        val deliveries: MutableList<List<String>>,
        val pending: MutableMap<String, CompletableDeferred<String>>,
    ) {
        fun prepare(url: String): CompletableDeferred<String> =
            CompletableDeferred<String>().also { pending[url] = it }

        fun assertSelectedAndCleared(url: String) {
            assertEquals(url, controller.activeSidecarSubtitleKey)
            val generation = assertNotNull(controller.currentGenerationFor(url))
            assertEquals(generation, view.getTag(R.id.player_view_sidecar_generation_tag))
            assertTrue(controller.sidecarTimedCues.isEmpty())
            assertEquals(emptyList(), deliveries.last())
        }

        fun assertNoActiveCue() {
            assertNull(controller.activeSidecarSubtitleKey)
            assertNull(view.getTag(R.id.player_view_sidecar_generation_tag))
            assertTrue(controller.sidecarTimedCues.isEmpty())
            assertEquals(emptyList(), deliveries.last())
        }

        fun assertOldStillVisible() {
            assertEquals(oldUrl, controller.activeSidecarSubtitleKey)
            assertEquals(oldGeneration, controller.currentGenerationFor(oldUrl))
            assertEquals(oldGeneration, view.getTag(R.id.player_view_sidecar_generation_tag))
            assertEquals(listOf("previous cue"), deliveries.last())
        }
    }

    private fun withPreparedSidecar(block: (Fixture) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val owner = AtomicBoolean(true)
        val deliveries = mutableListOf<List<String>>()
        val pending = mutableMapOf<String, CompletableDeferred<String>>()
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentPosition" -> 1_000L
                "isPlaying" -> false
                else -> error("Unexpected player interaction: ${method.name}")
            }
        } as Player
        val controller = SidecarSubtitleController(
            scope,
            { player },
            presentCues = {
                deliveries += it.map { cue -> cue.text?.toString().orEmpty() }
                it
            },
            admitRemoteSubtitle = owner::get,
            remoteSubtitleReader = { url, _, _ ->
                // The retired first fixture deliberately ignores cancellation until
                // its body becomes available; generation admission must still win.
                if (url.endsWith("/first.srt")) withContext(NonCancellable) {
                    pending.getValue(url).await()
                } else pending.getValue(url).await()
            },
        )
        try {
            val oldUrl = "https://example.invalid/previous.srt"
            val view = SubtitleView(RuntimeEnvironment.getApplication())
            controller.bindSubtitleView(view)
            // Preserve the actual AutoSync prepared-body path while testing the independent
            // direct remote replacement. No real network or parser stub is involved.
            assertTrue(controller.startSidecarAddonSubtitle(oldUrl, rawBodyLoader = { awaitCancellation() }))
            val oldGeneration = assertNotNull(controller.currentGenerationFor(oldUrl))
            assertTrue(controller.commitPreparedSidecarSubtitle(
                oldUrl,
                oldUrl,
                listOf(CuesWithTiming(listOf(Cue.Builder().setText("previous cue").build()), 0L, 5_000_000L)),
                oldGeneration,
            ))
            val fixture = Fixture(controller, view, owner, oldUrl, oldGeneration, deliveries, pending)
            fixture.assertOldStillVisible()
            block(fixture)
        } finally {
            controller.stopSidecarAddonSubtitle()
            controller.bindSubtitleView(null)
            scope.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun srt(text: String): String = "1\n00:00:00,000 --> 00:00:05,000\n$text\n\n"

    private fun awaitMain(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(condition(), "The real subtitle parser did not complete the current selection")
    }
}
