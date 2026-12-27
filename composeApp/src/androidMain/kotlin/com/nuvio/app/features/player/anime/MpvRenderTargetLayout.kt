package com.nuvio.app.features.player.anime

internal data class MpvRenderTargetSpec(val size: MpvTextureSize, val highPrecision: Boolean)
internal data class MpvRenderTargetLayout(val slots: List<MpvRenderTargetSpec>, val passSlots: List<Int?>)

/**
 * The bundled shaders write their entire target. Assign physical textures to
 * logical output versions that have disjoint lifetimes, without ever sampling
 * a texture attached to the current framebuffer. The input and final direct
 * output belong to Media3, not this allocation.
 */
internal fun planMpvRenderTargets(plan: MpvShaderPlan): MpvRenderTargetLayout {
    val passes = plan.passes
    val latest = mutableMapOf("MAIN" to -1)
    val lastRead = IntArray(passes.size) { it }
    for ((index, pass) in passes.withIndex()) {
        require(pass.size.width > 0 && pass.size.height > 0)
        for (binding in pass.binds) {
            val producer = requireNotNull(latest[binding]) { "Missing planned shader input $binding" }
            if (producer >= 0) lastRead[producer] = index
        }
        // A pass can read and overwrite the same name: resolve input versions first.
        latest[pass.target] = index
    }
    val directOutput = passes.lastOrNull()?.let { it.target == "MAIN" && it.size == plan.outputSize } == true
    if (!directOutput) {
        val finalMain = latest.getValue("MAIN")
        if (finalMain >= 0) lastRead[finalMain] = passes.size
    }

    val slots = mutableListOf<MpvRenderTargetSpec>()
    val slotLastRead = mutableListOf<Int>()
    val passSlots = passes.mapIndexed { index, pass ->
        if (directOutput && index == passes.lastIndex) null else {
            val spec = MpvRenderTargetSpec(pass.size, pass.target != "MAIN")
            // Strict inequality: the target must not be sampled by this draw.
            val existing = slots.indices.firstOrNull { slots[it] == spec && slotLastRead[it] < index }
            if (existing != null) {
                slotLastRead[existing] = lastRead[index]
                existing
            } else {
                slots.add(spec)
                slotLastRead.add(lastRead[index])
                slots.lastIndex
            }
        }
    }
    return MpvRenderTargetLayout(slots, passSlots)
}
