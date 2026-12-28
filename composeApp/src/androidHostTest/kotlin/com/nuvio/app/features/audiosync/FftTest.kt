package com.nuvio.app.features.audiosync

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class FftTest {
    @Test
    fun fusedStagesMatchOriginalRadixTwoRawBits() {
        val random = Random(4719)
        for (size in listOf(2, 4, 8, 16, 128, 256, 1_024, 4_096, 8_192, 16_384, 32_768, 65_536)) {
            val fft = Fft(size)
            repeat(3) { sample ->
                val re = DoubleArray(size + 2) { if (sample == 0) 0.0 else if (sample == 1) -0.0 else random.nextDouble(-100.0, 100.0) }
                val im = DoubleArray(size + 2) { if (sample == 0) -0.0 else if (sample == 1) 0.0 else random.nextDouble(-100.0, 100.0) }
                // The caller can give a scratch buffer larger than the transform.
                re[size] = 123.0
                im[size + 1] = -456.0
                for (inverse in listOf(false, true)) {
                    val expectedRe = re.copyOf()
                    val expectedIm = im.copyOf()
                    val actualRe = re.copyOf()
                    val actualIm = im.copyOf()
                    originalRadixTwo(size, expectedRe, expectedIm, inverse)
                    fft.transform(actualRe, actualIm, inverse)
                    assertBits(expectedRe, actualRe, size, inverse)
                    assertBits(expectedIm, actualIm, size, inverse)
                }
            }
        }
    }

    @Test
    fun aliasedLegacyBuffersKeepTheirOriginalTransform() {
        val actual = doubleArrayOf(1.0, -0.0, 2.0, 4.0, 9.0, -3.0, 0.5, 6.0)
        val expected = actual.copyOf()
        originalRadixTwo(8, expected, expected, inverse = false)
        Fft(8).transform(actual, actual)
        assertBits(expected, actual, 8, false)
    }

    private fun assertBits(expected: DoubleArray, actual: DoubleArray, size: Int, inverse: Boolean) {
        for (index in expected.indices) {
            val expectedBits = expected[index].toRawBits()
            val actualBits = actual[index].toRawBits()
            if (expectedBits != actualBits) {
                assertEquals(expectedBits, actualBits, "size=$size inverse=$inverse index=$index")
            }
        }
    }

    // Independent sequential stage oracle, deliberately retaining the old arithmetic
    // and twiddle construction. Exact bits matter: tiny correlation changes can move a lock.
    private fun originalRadixTwo(size: Int, re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val cosTable = DoubleArray(size / 2) { cos(2.0 * PI * it / size) }
        val sinTable = DoubleArray(size / 2) { sin(2.0 * PI * it / size) }
        for (index in 0 until size) {
            var value = index
            var reversed = 0
            repeat(size.countTrailingZeroBits()) {
                reversed = (reversed shl 1) or (value and 1)
                value = value ushr 1
            }
            if (reversed > index) {
                val r = re[index]; re[index] = re[reversed]; re[reversed] = r
                val i = im[index]; im[index] = im[reversed]; im[reversed] = i
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var half = 1
        while (half < size) {
            val step = size / (half * 2)
            for (start in 0 until size step half * 2) {
                var k = 0
                for (j in start until start + half) {
                    val l = j + half
                    val wr = cosTable[k]
                    val wi = sign * sinTable[k]
                    val xr = re[l] * wr - im[l] * wi
                    val xi = re[l] * wi + im[l] * wr
                    re[l] = re[j] - xr
                    im[l] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    k += step
                }
            }
            half *= 2
        }
    }
}
