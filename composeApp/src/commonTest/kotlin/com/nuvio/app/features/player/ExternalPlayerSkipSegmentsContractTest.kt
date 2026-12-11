package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.SkipInterval
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class ExternalPlayerSkipSegmentsContractTest {
    @Test
    fun serializesOrderedIntervalsWithTheExternalPlayerFieldContract() {
        val intervals = listOf(
            SkipInterval(1.25, 12.5, "intro", "introdb"),
            SkipInterval(90.0, 110.0, "movie-credits", "introdb"),
            SkipInterval(111.0, 118.75, "post-credits", "introdb"),
        )

        val segments = Json.parseToJsonElement(intervals.toSkipSegmentsJson()).jsonArray

        assertEquals(3, segments.size)
        assertEquals(setOf("type", "start", "end"), segments[0].jsonObject.keys)
        assertEquals("intro", segments[0].jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals(1.25, segments[0].jsonObject.getValue("start").jsonPrimitive.double)
        assertEquals(12.5, segments[0].jsonObject.getValue("end").jsonPrimitive.double)
        assertEquals("end-credits", segments[1].jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals(90.0, segments[1].jsonObject.getValue("start").jsonPrimitive.double)
        assertEquals(110.0, segments[1].jsonObject.getValue("end").jsonPrimitive.double)
        assertEquals("post-credits", segments[2].jsonObject.getValue("type").jsonPrimitive.content)
    }

    @Test
    fun emptyIntervalsSerializeAsAnEmptyArray() {
        assertEquals("[]", emptyList<SkipInterval>().toSkipSegmentsJson())
    }
}
