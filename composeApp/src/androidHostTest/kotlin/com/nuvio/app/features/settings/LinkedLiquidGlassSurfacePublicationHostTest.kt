package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.encodeLiquidGlassSurfaceSettings
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LinkedLiquidGlassSurfacePublicationHostTest {
    private fun seeded(): LiquidGlassSurfacesSettings =
        LiquidGlassSurface.entries.fold(LiquidGlassSurfacesSettings()) { state, surface ->
            state.withSurface(
                surface,
                LiquidGlassSurfaceOverrides(
                    cornerRadiusPercent = 1f + surface.ordinal,
                    defaultIconColorArgb = 0xff000100.toInt() + surface.ordinal,
                    tintOpacity = surface.ordinal / 40f,
                ),
            )
        }

    @Test
    fun atomicAndSequentialEditsProduceIdenticalPersistedBytesForEveryGroup() {
        val original = seeded()
        for (group in LiquidGlassSurfaceGroup.entries) {
            for (selected in group.surfaces) {
                val changed = original.forSurface(selected).copy(
                    enabled = false,
                    material = LiquidGlassMaterial.CLEAR,
                    cornerRadiusPercent = 46f,
                    blurRadiusDp = 60f,
                    refractionHeightDp = 72f,
                    defaultIconColorArgb = 0x00123456,
                )
                for (refractionSupported in listOf(false, true)) {
                    val updates = linkedLiquidGlassSurfaceUpdates(group, selected, original, changed, refractionSupported)
                    val sequential = updates.fold(original) { state, (target, overrides) ->
                        state.withSurface(target, overrides).sanitized()
                    }
                    val atomic = applyLinkedLiquidGlassSurfaceUpdates(original, updates)
                    assertEquals(encodeLiquidGlassSurfaceSettings(sequential), encodeLiquidGlassSurfaceSettings(atomic))
                }
            }
        }
    }

    @Test
    fun realGlobalSnapshotAndDraftFlowEachObserveOneCompleteLinkedEdit() = runBlocking {
        val previousGlobal = LiquidGlassSettings.surfaceOverrides
        val original = seeded().sanitized()
        val state = MutableStateFlow(original)
        val ownership = ProfileSettingsOwnership(1)
        val owner = ownership.beginSelection(1) {}
        assertTrue(ownership.finishSelection(owner))
        val group = LiquidGlassSurfaceGroup.DETAIL_PAGE
        val selected = group.surfaces.first()
        val updates = linkedLiquidGlassSurfaceUpdates(
            group, selected, original, original.forSurface(selected).copy(enabled = false, tintOpacity = 0.8f), true,
        )
        val expected = updates.fold(original) { settings, (surface, overrides) -> settings.withSurface(surface, overrides).sanitized() }
        val globalObserved = mutableListOf<LiquidGlassSurfacesSettings>()
        val draftObserved = mutableListOf<LiquidGlassSurfacesSettings>()
        val globalReached = CompletableDeferred<Unit>()
        var globalPublications = 0
        LiquidGlassSettings.surfaceOverrides = original
        Snapshot.sendApplyNotifications()
        val globalJob = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            snapshotFlow { LiquidGlassSettings.surfaceOverrides }.collect {
                globalObserved += it
                if (it == expected) globalReached.complete(Unit)
            }
        }
        val draftJob = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            state.collect { draftObserved += it }
        }
        try {
            fun commit(): Boolean = publishLinkedLiquidGlassSurfaceUpdates(
                owner, state, updates, ownership::runIfCurrent,
            ) {
                globalPublications++
                LiquidGlassSettings.surfaceOverrides = it
                Snapshot.sendApplyNotifications()
            }
            assertTrue(commit())
            withTimeout(5_000) { globalReached.await() }
            assertEquals(listOf(original, expected), globalObserved)
            assertEquals(listOf(original, expected), draftObserved)
            assertEquals(expected, LiquidGlassSettings.surfaceOverrides)
            assertEquals(1, globalPublications)
            assertTrue(commit())
            Snapshot.sendApplyNotifications()
            yield()
            assertEquals(listOf(original, expected), globalObserved)
            assertEquals(listOf(original, expected), draftObserved)
            assertEquals(1, globalPublications)
        } finally {
            globalJob.cancelAndJoin()
            draftJob.cancelAndJoin()
            LiquidGlassSettings.surfaceOverrides = previousGlobal
            Snapshot.sendApplyNotifications()
        }
    }
}
