package com.nuvio.app.features.settings

import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceOverrides
import com.nuvio.app.core.ui.glass.LiquidGlassSurfacesSettings
import com.nuvio.app.core.ui.glass.effectiveLiquidGlassMaterial
import com.nuvio.app.core.ui.glass.liquidGlassSurfaceRecipe
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import kotlinx.coroutines.flow.MutableStateFlow

/** Keep the former editor order and each target's independent shape/icon recipe. */
internal fun linkedLiquidGlassSurfaceUpdates(
    group: LiquidGlassSurfaceGroup,
    selected: LiquidGlassSurface,
    settings: LiquidGlassSurfacesSettings,
    selectedOverrides: LiquidGlassSurfaceOverrides,
    refractionSupported: Boolean,
): List<Pair<LiquidGlassSurface, LiquidGlassSurfaceOverrides>> {
    val shared = resolvedLinkedGlassEffects(selected, selectedOverrides, refractionSupported)
    return group.surfaces.map { target ->
        val base = if (target == selected) selectedOverrides else settings.forSurface(target)
        target to base.withGlassEffectFrom(shared)
    }
}

/** Per-target sanitation is retained; the expensive full-map sanitation happens once. */
internal fun applyLinkedLiquidGlassSurfaceUpdates(
    current: LiquidGlassSurfacesSettings,
    updates: List<Pair<LiquidGlassSurface, LiquidGlassSurfaceOverrides>>,
): LiquidGlassSurfacesSettings = if (updates.isEmpty()) current else
    updates.fold(current) { settings, (surface, overrides) -> settings.withSurface(surface, overrides) }.sanitized()

/**
 * A linked edit is one local profile-owned draft transaction. The supplied owner boundary
 * must permit only the exact current ready selection and must not perform I/O.
 * An accepted no-op returns true without publishing intermediate or duplicate settings.
 */
internal fun publishLinkedLiquidGlassSurfaceUpdates(
    owner: ProfileSettingsOwner?,
    state: MutableStateFlow<LiquidGlassSurfacesSettings>,
    updates: List<Pair<LiquidGlassSurface, LiquidGlassSurfaceOverrides>>,
    withCurrentOwner: (ProfileSettingsOwner, () -> Boolean) -> Boolean?,
    publishGlobal: (LiquidGlassSurfacesSettings) -> Unit,
): Boolean {
    if (owner == null || updates.isEmpty()) return false
    return withCurrentOwner(owner) {
        val current = state.value
        val updated = applyLinkedLiquidGlassSurfaceUpdates(current, updates)
        if (updated != current) {
            state.value = updated
            publishGlobal(updated)
        }
        true
    } == true
}

private fun resolvedLinkedGlassEffects(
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
