package com.nuvio.app.features.settings

import com.nuvio.app.core.ui.glass.LiquidGlassMaterial
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.effectiveLiquidGlassMaterial
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkedLiquidGlassSurfaceUpdatesTest {
    private fun seeded(): LiquidGlassSurfacesSettings =
        LiquidGlassSurface.entries.fold(LiquidGlassSurfacesSettings()) { state, surface ->
            state.withSurface(
                surface,
                LiquidGlassSurfaceOverrides(
                    cornerRadiusPercent = (1 + surface.ordinal).toFloat(),
                    defaultIconColorArgb = 0xff000100.toInt() + surface.ordinal,
                    tintOpacity = surface.ordinal / 40f,
                ),
            )
        }.copy(homeHeroIndicator = LiquidGlassSurfaceOverrides(blurRadiusDp = 99f, tintOpacity = Float.NaN))

    @Test
    fun everyGroupAndSelectedSurfacePreservesExactLegacyFinalSettingsAndOrder() {
        val original = seeded()
        for (group in LiquidGlassSurfaceGroup.entries) {
            for (selected in group.surfaces) {
                val current = original.forSurface(selected)
                val slider = current.copy(
                    enabled = false,
                    material = LiquidGlassMaterial.CLEAR,
                    cornerRadiusPercent = if (selected.ordinal % 2 == 0) 0f else 45f,
                    defaultIconColorArgb = 0x00123456,
                    blurRadiusDp = 99f,
                    refractionHeightDp = 100f,
                    refractionAmountDp = Float.POSITIVE_INFINITY,
                    tintOpacity = 0.73f,
                    withVibrancy = false,
                    withHighlight = true,
                    withShadow = true,
                    chromaticAberration = true,
                    depthEffect = true,
                )
                for (selectedOverrides in listOf(current, slider)) {
                    for (refractionSupported in listOf(false, true)) {
                        val shared = legacyResolvedGlassEffects(selected, selectedOverrides, refractionSupported)
                        val legacyUpdates = group.surfaces.map { target ->
                            val base = if (target == selected) selectedOverrides else original.forSurface(target)
                            target to base.withGlassEffectFrom(shared)
                        }
                        val actual = linkedLiquidGlassSurfaceUpdates(
                            group, selected, original, selectedOverrides, refractionSupported,
                        )
                        assertEquals(group.surfaces, actual.map { it.first })
                        assertEquals(legacyUpdates, actual)
                        val sequential = legacyUpdates.fold(original) { state, (target, override) ->
                            state.withSurface(target, override).sanitized()
                        }
                        val batched = applyLinkedLiquidGlassSurfaceUpdates(original, actual)
                        assertEquals(sequential, batched, "$group/$selected/$refractionSupported")
                        group.surfaces.filterNot { it == selected }.forEach { target ->
                            assertEquals(original.forSurface(target).cornerRadiusPercent, batched.forSurface(target).cornerRadiusPercent)
                            assertEquals(original.forSurface(target).defaultIconColorArgb, batched.forSurface(target).defaultIconColorArgb)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun oneAcceptedEventPublishesExactlyOneCompleteFlowAndGlobalStateAndNoopPublishesNothing() = runTest {
        val original = seeded().sanitized()
        val state = MutableStateFlow(original)
        val global = mutableListOf<LiquidGlassSurfacesSettings>()
        val observed = mutableListOf<LiquidGlassSurfacesSettings>()
        val observer = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            state.collect { observed += it }
        }
        try {
            val ownership = ProfileSettingsOwnership(1)
            val owner = ownership.beginSelection(1) {}
            assertTrue(ownership.finishSelection(owner))
            val group = LiquidGlassSurfaceGroup.DETAIL_PAGE
            val selected = group.surfaces.first()
            val updates = linkedLiquidGlassSurfaceUpdates(
                group, selected, original, original.forSurface(selected).copy(enabled = false, tintOpacity = 0.8f), true,
            )
            val expected = updates.fold(original) { acc, (surface, overrides) -> acc.withSurface(surface, overrides).sanitized() }
            val commit: (ProfileSettingsOwner?) -> Boolean = { input ->
                publishLinkedLiquidGlassSurfaceUpdates(input, state, updates, ownership::runIfCurrent) { global += it }
            }
            assertTrue(commit(owner))
            assertEquals(listOf(original, expected), observed)
            assertEquals(listOf(expected), global)
            assertEquals(expected, state.value)
            assertTrue(commit(owner))
            assertEquals(listOf(original, expected), observed)
            assertEquals(listOf(expected), global)
        } finally { observer.cancelAndJoin() }
    }

    @Test
    fun unreadyNullAndRevokedOwnersCannotPublishEvenAtSameProfileIndex() = runTest {
        val original = seeded().sanitized()
        val state = MutableStateFlow(original)
        val global = mutableListOf<LiquidGlassSurfacesSettings>()
        val observed = mutableListOf<LiquidGlassSurfacesSettings>()
        val observer = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            state.collect { observed += it }
        }
        try {
            val ownership = ProfileSettingsOwnership(1)
            val owner = ownership.beginSelection(1) {}
            val group = LiquidGlassSurfaceGroup.CATEGORY_HEADER
            val selected = group.surfaces.first()
            val updates = linkedLiquidGlassSurfaceUpdates(
                group, selected, original, original.forSurface(selected).copy(enabled = false), true,
            )
            fun commit(input: ProfileSettingsOwner?): Boolean =
                publishLinkedLiquidGlassSurfaceUpdates(input, state, updates, ownership::runIfCurrent) { global += it }
            assertFalse(commit(null))
            assertFalse(commit(owner))
            assertTrue(ownership.finishSelection(owner))
            val replacement = ownership.beginSelection(1) {}
            assertFalse(commit(owner))
            assertFalse(commit(replacement))
            assertTrue(ownership.finishSelection(replacement))
            assertFalse(commit(owner))
            assertEquals(listOf(original), observed)
            assertTrue(global.isEmpty())
            assertEquals(original, state.value)
            assertTrue(commit(replacement))
            assertEquals(2, observed.size)
            assertEquals(1, global.size)
        } finally { observer.cancelAndJoin() }
    }
}

// Exact pre-batch editor recipe, with platform support made explicit for the comparison oracle.
private fun legacyResolvedGlassEffects(
    surface: LiquidGlassSurface,
    overrides: LiquidGlassSurfaceOverrides,
    refractionSupported: Boolean,
): LiquidGlassSurfaceOverrides {
    val recipe = liquidGlassSurfaceRecipe(surface, overrides)
    return overrides.copy(
        enabled = overrides.enabled ?: surface.defaultEnabled,
        blurRadiusDp = overrides.blurRadiusDp ?: recipe.blurRadiusDp,
        refractionHeightDp = overrides.refractionHeightDp ?: recipe.refractionHeightDp,
        refractionAmountDp = overrides.refractionAmountDp ?: recipe.refractionAmountDp,
        tintOpacity = overrides.tintOpacity ?: recipe.tintOpacity,
        withVibrancy = overrides.withVibrancy ?: true,
        withHighlight = overrides.withHighlight ?: surface.defaultWithHighlight,
        withShadow = overrides.withShadow ?: surface.defaultWithShadow,
        chromaticAberration = overrides.chromaticAberration ?: false,
        depthEffect = overrides.depthEffect ?: false,
        material = effectiveLiquidGlassMaterial(
            surface = surface,
            material = overrides.material,
            refractionSupported = refractionSupported,
            cornerRadiusPercent = recipe.cornerRadiusPercent,
        ),
    ).sanitized()
}
