import com.nuvio.app.features.audiosync.before.Fft as Before
import com.nuvio.app.features.audiosync.after.Fft as After
import java.lang.management.ManagementFactory
import kotlin.random.Random

private const val size = 256 // SileroVad.STFT_SIZE
private val transforms = System.getProperty("transforms", "8192").toInt()
private val clock = ManagementFactory.getThreadMXBean()
private val before = Before(size)
private val after = After(size)
private val input = Random(747)
private val windows = Array(64) { DoubleArray(size) { input.nextDouble(-1.0, 1.0) } }
private val re = DoubleArray(size)
private val im = DoubleArray(size)
private var expected: Long? = null

private fun sample(old: Boolean): Double {
    var checksum = 0L
    val start = clock.currentThreadCpuTime
    repeat(transforms) { i ->
        windows[i % windows.size].copyInto(re)
        im.fill(0.0)
        if (old) before.transform(re, im) else after.transform(re, im)
        val bin = i % (size / 2 + 1)
        checksum = checksum * 31 + re[bin].toRawBits() + im[bin].toRawBits()
    }
    val elapsed = clock.currentThreadCpuTime - start
    if (expected == null) expected = checksum
    check(expected == checksum && elapsed > 0L)
    return elapsed / 1e6
}

fun main() {
    check(clock.isCurrentThreadCpuTimeSupported && clock.isThreadCpuTimeEnabled)
    for (window in windows) {
        val x1 = window.copyOf()
        val x2 = window.copyOf()
        val y1 = DoubleArray(size)
        val y2 = DoubleArray(size)
        before.transform(x1, y1)
        after.transform(x2, y2)
        check(x1.contentEquals(x2) && y1.contentEquals(y2))
    }
    repeat(14) { sample(true); sample(false) }
    System.err.println("64 windows equal, checksum=$expected, $transforms transforms/sample")
    val replication = transforms == 8192
    val orderRandom = Random(if (replication) 936 else 819)
    println("experiment,order,a_ms,b_ms")
    for (exp in listOf("aa", "regression", "improvement")) {
        val oldA = exp == "improvement"
        val oldB = exp == "regression"
        val orders = if (replication) List(24) { orderRandom.nextBoolean() }
            else List(24) { it < 12 }.shuffled(orderRandom)
        for (ab in orders) {
            val first = sample(if (ab) oldA else oldB)
            val second = sample(if (ab) oldB else oldA)
            if (ab) println("$exp,AB,$first,$second") else println("$exp,BA,$second,$first")
        }
    }
}
