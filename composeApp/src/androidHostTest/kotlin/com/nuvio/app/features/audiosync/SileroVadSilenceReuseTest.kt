package com.nuvio.app.features.audiosync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.io.File

class SileroVadSilenceReuseTest {
    private val bytes = File("src/commonMain/composeResources/files/silero_vad_v5_16k.bin").readBytes()
    private fun state(v: Any, name: String): FloatArray =
        v.javaClass.getDeclaredField(name).apply { isAccessible=true }.get(v) as FloatArray

    @Test fun exactOutputAndRecurrentStateAcrossSilenceSpeechAndReset() {
        val weights = SileroVadWeights.read(bytes)
        val reference = SileroVad(weights)
        val candidate = SileroVad(weights)
        val cacheFlag = SileroVad::class.java.getDeclaredField("lastEncoderWasPositiveZero").apply { isAccessible = true }
        val rng=Random(4711)
        val frames=512
        val padded=FloatArray(frames+14)
        val names=listOf("context","padded","enc3","lstmInput","cell","gates")
        var count=0
        fun frame(kind:Int, offset:Int=7) {
            padded.fill(901f)
            for(i in 0 until frames) {
                padded[offset+i]=when(kind) {
                    0->0f
                    1->if(i%3==0) -0f else 0f
                    2->(rng.nextFloat()-0.5f)*0.4f
                    3->if(i==511) Float.fromBits(1) else 0f
                    4->if(i==0) -0f else 0f
                    else->(i%37-18)/64f
                }
            }
            // Force the independent instance to execute the unchanged encoder every time.
            cacheFlag.setBoolean(reference, false)
            val a=reference.process(padded,offset);val b=candidate.process(padded,offset)
            assertEquals(a.toRawBits(),b.toRawBits(),"result frame $count kind $kind")
            for(n in names) {
                val x=state(reference,n);val y=state(candidate,n)
                assertEquals(x.size,y.size)
                for(i in x.indices)assertEquals(x[i].toRawBits(),y[i].toRawBits(),"state $n/$i frame $count")
            }
            count++
        }
        repeat(30){frame(0)}
        frame(1);repeat(10){frame(0)};frame(2);repeat(30){frame(0)}
        frame(3);repeat(5){frame(0)};frame(4);repeat(5){frame(0)}
        repeat(30){frame(if(it%3==0)0 else 2)}
        reference.reset();candidate.reset();repeat(20){frame(0)}
        repeat(25){frame(rng.nextInt(0,6),offset=it%15)}
        assertTrue(count>=150)
    }

    @Test fun cacheOnlyExactPositiveZeroAndNotLstm() {
        val c=SileroVad(SileroVadWeights.read(bytes))
        val field=c.javaClass.getDeclaredField("lastEncoderWasPositiveZero").apply { isAccessible=true }
        fun flag()=field.getBoolean(c)
        val zero=FloatArray(512)
        val minus=zero.copyOf().apply { this[100]=-0f }
        c.process(zero);assertTrue(flag())
        val oldCell=state(c,"cell").map { it.toRawBits() }
        c.process(zero);assertTrue(flag())
        val newCell=state(c,"cell").map { it.toRawBits() }
        assertTrue(oldCell!=newCell, "LSTM must advance during repeated silence")
        c.process(minus);assertEquals(false,flag())
        c.process(zero);assertTrue(flag())
        c.process(zero.copyOf().apply { this[511]=0.1f });assertEquals(false,flag())
        c.process(zero);assertEquals(false,flag(),"Previous nonzero context remains in padded input")
        c.process(zero);assertTrue(flag())
        c.reset();assertEquals(false,flag())
    }
}
