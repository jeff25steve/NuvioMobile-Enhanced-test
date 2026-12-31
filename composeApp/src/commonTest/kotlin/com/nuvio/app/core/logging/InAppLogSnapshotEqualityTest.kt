package com.nuvio.app.core.logging

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class InAppLogSnapshotEqualityTest {
    private fun entry(message: String) = InAppLogEntry(
        "12:00:00", InAppLogLevel.Info, "App", "App", message, "12:00:00 [Info] [App] $message",
    )

    @Test fun exactUniformFullWindowCanReuseSnapshotJustAsStateFlowConflatesIt() {
        val message = entry("same")
        var snapshot = InAppLogSnapshot.Empty
        repeat(129) { snapshot = snapshot.append(message.copy(), 129) }
        assertSame(snapshot, snapshot.append(message.copy(), 129))
        assertEquals(List(129) { message }, snapshot)
    }

    @Test fun equalityAndHashRemainStructuralAcrossEveryChunkBoundaryAndEviction() {
        val random = Random(31)
        for (limit in listOf(1, 63, 64, 65, 129)) {
            var snapshot = InAppLogSnapshot.Empty
            var expected = emptyList<InAppLogEntry>()
            var rebuilt = InAppLogSnapshot.Empty
            repeat(400) { index ->
                val row = entry(if (index % 80 < 60) "repeat-${index / 80}" else "random-${random.nextInt(7)}")
                snapshot = snapshot.append(row, limit)
                expected = (expected + row).takeLast(limit)
                rebuilt = InAppLogSnapshot.Empty
                expected.forEach { rebuilt = rebuilt.append(it.copy(), limit) }
                assertEquals(expected, snapshot)
                assertEquals(snapshot, expected)
                assertEquals(snapshot, rebuilt)
                assertEquals(rebuilt, snapshot)
                assertEquals(expected.hashCode(), snapshot.hashCode())
            }
        }
    }
}
