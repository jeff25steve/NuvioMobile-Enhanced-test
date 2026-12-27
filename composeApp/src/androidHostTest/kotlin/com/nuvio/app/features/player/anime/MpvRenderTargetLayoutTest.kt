package com.nuvio.app.features.player.anime

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MpvRenderTargetLayoutTest {
    private val size = MpvTextureSize(16, 12)
    private fun pass(target: String, vararg binds: String, size: MpvTextureSize = this.size) =
        MpvPlannedPass(
            MpvUserShaderPass(target, "MAIN", binds.toList(), target, null, null, null, ""),
            binds.toList(), target, size,
        )

    @Test
    fun lastReadCannotAliasOutputOfSameDraw() {
        val plan = MpvShaderPlan(listOf(
            pass("a", "MAIN"), pass("b", "a"), pass("c", "b"), pass("MAIN", "c"),
        ), size)
        val layout = planMpvRenderTargets(plan)
        assertNotEquals(layout.passSlots[0], layout.passSlots[1])
        assertEquals(layout.passSlots[0], layout.passSlots[2])
        assertEquals(null, layout.passSlots[3])
        assertEquals(2, layout.slots.size)
        verifyBindings(plan, layout)
    }

    @Test
    fun keepsLatestMainUntilImplicitCopyAndNeverMixesFormatsOrSizes() {
        val plan = MpvShaderPlan(listOf(
            pass("MAIN", "MAIN"), pass("a", "MAIN"),
            pass("MAIN", "a"), pass("b", "a", size = MpvTextureSize(8, 6)),
            pass("c", "b"), pass("d", "c"),
        ), MpvTextureSize(20, 15))
        val layout = planMpvRenderTargets(plan)
        assertNotEquals(layout.passSlots[0], layout.passSlots[1])
        assertNotEquals(layout.passSlots[3], layout.passSlots[4])
        verifyBindings(plan, layout)
        assertEquals(null, planMpvRenderTargets(MpvShaderPlan(emptyList(), size)).passSlots.firstOrNull())
    }

    @Test
    fun repeatedNamesKeepOldValueUntilItsLastConsumer() {
        val plan = MpvShaderPlan(listOf(
            pass("a", "MAIN"), pass("b", "a"), pass("a", "a", "b"),
            pass("c", "a"), pass("MAIN", "c", "b"),
        ), size)
        verifyBindings(plan, planMpvRenderTargets(plan))
    }

    @Test
    fun rejectsMissingInputRatherThanAliasingUnknownTexture() {
        assertFailsWith<IllegalArgumentException> {
            planMpvRenderTargets(MpvShaderPlan(listOf(pass("a", "missing")), size))
        }
    }

    @Test
    fun randomizedPlansMatchIndependentDedicatedTargetOracle() {
        val random = Random(647)
        val names = listOf("MAIN", "a", "b", "c", "d")
        repeat(1500) {
            val available = mutableSetOf("MAIN")
            val passes = List(random.nextInt(0, 40)) {
                val target = names.random(random)
                val binds = available.shuffled(random).take(random.nextInt(1, available.size + 1))
                available.add(target)
                pass(target, *binds.toTypedArray(), size = if (random.nextBoolean()) size else MpvTextureSize(8, 6))
            }
            val plan = MpvShaderPlan(passes, if (random.nextBoolean()) size else MpvTextureSize(8, 6))
            verifyBindings(plan, planMpvRenderTargets(plan))
        }
    }

    @Test
    fun actualBundledQualityPlanReusesOnlyDeadTextureVersions() {
        fun shader(name: String) = MpvUserShaderParser.parse(File("src/androidMain/assets/anime4k/$name").readText())
        val quality = shader("Anime4K_Restore_CNN_S.glsl") + shader("Anime4K_Darken_HQ.glsl") + shader("Anime4K_Thin_HQ.glsl")
        val upscale = shader("Anime4K_Upscale_CNN_x2_S.glsl")
        val sharp = shader("Nuvio_Line_Sharpen.glsl")
        val input = MpvTextureSize(1920, 1080)
        val output = MpvTextureSize(2560, 1440)
        val plan = MpvUserShaderParser.plan(quality + upscale + sharp, input, output).copy(outputSize = output)
        val layout = planMpvRenderTargets(plan)
        assertEquals(23, plan.passes.size)
        assertEquals(7, layout.slots.size)
        assertEquals(132_710_400L, layout.slots.sumOf { spec ->
            spec.size.width.toLong() * spec.size.height * if (spec.highPrecision) 8 else 4
        })
        verifyBindings(plan, layout)
        for (resolution in listOf(MpvTextureSize(1280, 720), input, MpvTextureSize(2560, 1440), MpvTextureSize(3840, 2160))) {
            for (chain in listOf(sharp, quality + sharp, upscale, quality + upscale + sharp)) {
                val p = MpvUserShaderParser.plan(chain, resolution, output)
                verifyBindings(p, planMpvRenderTargets(p))
            }
        }
    }

    // Simulate each draw using unique producer IDs as texels. The dedicated oracle retains
    // every logical version; the proposed physical storage is overwritten on every draw.
    private fun verifyBindings(plan: MpvShaderPlan, layout: MpvRenderTargetLayout) {
        val logical = mutableMapOf("MAIN" to -1)
        val physical = mutableMapOf<String, Int?>("MAIN" to null)
        val slotContents = IntArray(layout.slots.size) { Int.MIN_VALUE }
        assertEquals(plan.passes.size, layout.passSlots.size)
        for ((index, pass) in plan.passes.withIndex()) {
            val slot = layout.passSlots[index]
            val direct = index == plan.passes.lastIndex && pass.target == "MAIN" && pass.size == plan.outputSize
            assertEquals(direct, slot == null)
            for (binding in pass.binds) {
                val readSlot = physical.getValue(binding)
                assertEquals(logical.getValue(binding), readSlot?.let { slotContents[it] } ?: -1)
                if (slot != null) assertNotEquals(slot, readSlot, "Framebuffer feedback at pass $index")
            }
            if (slot != null) {
                assertEquals(MpvRenderTargetSpec(pass.size, pass.target != "MAIN"), layout.slots[slot])
                slotContents[slot] = index
                physical[pass.target] = slot
            }
            logical[pass.target] = index
        }
        val last = plan.passes.lastOrNull()
        if (last == null || last.target != "MAIN" || last.size != plan.outputSize) {
            assertEquals(logical.getValue("MAIN"), physical.getValue("MAIN")?.let { slotContents[it] } ?: -1)
        }
        assertTrue(layout.slots.size <= layout.passSlots.count { it != null })
    }
}
