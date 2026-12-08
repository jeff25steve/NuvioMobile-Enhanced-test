package com.nuvio.app.features.plugins

import kotlin.test.Test
import kotlin.test.assertEquals

class PluginMediaTypeTest {
    @Test
    fun `declared series type is restored after mobile normalization`() {
        assertEquals("series", jsPluginMediaType("series", listOf("series"), 1, 1))
        assertEquals("series", jsPluginMediaType("tv", listOf("series"), 1, 1))
        assertEquals("series", jsPluginMediaType("TV", listOf("SERIES", "tv"), 0, 1))
    }

    @Test
    fun `legacy tv plugins continue receiving tv`() {
        assertEquals("tv", jsPluginMediaType("tv", listOf("movie", "tv"), 1, 1))
        assertEquals("tv", jsPluginMediaType("series", listOf("tv"), 1, 1))
        assertEquals("tv", jsPluginMediaType("tv", emptyList(), 1, 1))
    }

    @Test
    fun `declared episodic aliases are preserved when supported`() {
        assertEquals("show", jsPluginMediaType("show", listOf("show"), 1, 1))
        assertEquals("other", jsPluginMediaType("other", listOf("other"), 1, 1))
        assertEquals("other", jsPluginMediaType("tv", listOf("other"), 1, 1))
    }

    @Test
    fun `episodic aliases are normalized when the plugin does not declare them`() {
        assertEquals("tv", jsPluginMediaType("show", listOf("tv"), 1, 1))
        assertEquals("tv", jsPluginMediaType("other", listOf("tv"), 1, 1))
    }

    @Test
    fun `missing episode coordinates use the normalized type`() {
        assertEquals("tv", jsPluginMediaType("series", listOf("series"), null, 1))
        assertEquals("tv", jsPluginMediaType("series", listOf("series"), 1, null))
        assertEquals("tv", jsPluginMediaType("series", listOf("series"), null, null))
    }

    @Test
    fun `custom and non episodic media types remain unchanged`() {
        for (type in listOf("movie", "anime", "channel", "custom")) {
            assertEquals(type, jsPluginMediaType(type, listOf("series", type), 1, 1))
            assertEquals(type, jsPluginMediaType(type, listOf("series", type), null, null))
        }
    }
}
