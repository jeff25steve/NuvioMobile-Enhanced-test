package com.nuvio.build

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringLayoutsTest {
    private val languages = listOf(
        """setOf(), "${'$'}{MD}values/strings.commonMain.cvr"""",
        """setOf(LanguageQualifier("fr"), ), "${'$'}{MD}values-fr/strings.commonMain.cvr"""",
        """setOf(LanguageQualifier("zh"), ScriptQualifier("Hant"), ), "${'$'}{MD}values-b+zh+Hant/strings.commonMain.cvr"""",
    )

    private fun entry(n: Int, layout: List<String> = languages) = buildString {
        appendLine("@delegate:ResourceContentHash($n)")
        appendLine("internal val Res.string.key$n: StringResource by lazy {")
        appendLine("      StringResource(\"string:key$n\", \"key$n\", setOf(")
        layout.forEachIndexed { index, prefix ->
            appendLine("        ResourceItem($prefix, ${100 * n + index}, ${10 * n + index}),")
        }
        appendLine("      ))")
        appendLine("    }")
    }

    @Test
    fun onlyExactOrderedLayoutsShareCode() {
        val reordered = entry(4, languages.reversed())
        val otherFile = entry(5).replace("strings.commonMain", "extra.commonMain")
        val source = entry(1) + reordered + entry(2) + otherFile + entry(3)
        val output = outlineStringLayouts(source)
        assertEquals(1, output.lines().count { it.startsWith("private fun ") })
        assertTrue(reordered in output && otherFile in output)
        assertTrue("layout0(100, 10, 101, 11, 102, 12)" in output)
        assertTrue("layout0(300, 30, 301, 31, 302, 32)" in output)
        fun declarations(text: String) = text.lines().filter {
            it.contains("by lazy") || it.contains("ResourceContentHash")
        }
        assertEquals(declarations(source), declarations(output))
        languages.forEachIndexed { i, prefix -> assertTrue("ResourceItem($prefix, a$i, b$i)" in output) }
        assertEquals(output, outlineStringLayouts(output))
    }

    @Test
    fun interleavedGroupsRetainTheirOwnRangesAndUnrecognizedNeighbors() {
        val alternate = languages.reversed()
        val unsupported = entry(0).replace("LanguageQualifier", "UnknownQualifier")
        val source = unsupported + (1..6).joinToString("") {
            entry(it, if (it % 2 == 0) alternate else languages)
        }
        val output = outlineStringLayouts(source)
        assertTrue(output.startsWith(unsupported))
        assertEquals(2, output.lines().count { it.startsWith("private fun ") })
        for (n in 1..6) {
            val name = if (n % 2 == 0) "layout1" else "layout0"
            val ranges = (0..2).joinToString { "${100 * n + it}, ${10 * n + it}" }
            assertTrue("""key$n", $name($ranges))""" in output)
        }
        assertTrue("ResourceItem(${alternate.first()}, a0, b0)" in output.substringAfter("private fun layout1"))
    }

    @Test
    fun smallUncommonOrUnsupportedRowsRemainUntouched() {
        val source = entry(1) + entry(2) + entry(3)
        for (text in listOf(
            entry(1) + entry(2),
            source.replace("LanguageQualifier", "NewQualifier"),
            source.replace("100, 10", "offset(), 10"),
            source.replace("strings.commonMain.cvr", "other.file"),
            source.replace("\n", "\r\n"),
            (1..3).joinToString("") { entry(it, languages.take(2)) },
            (1..3).joinToString("") { entry(it, List(49) { languages.first() }) },
        )) assertEquals(text, outlineStringLayouts(text))
    }

    @Test
    fun indexedLayoutSharesInitializerButKeepsOriginalIdHashAndOrderedRanges() {
        val source = entry(3) + entry(1) + entry(2)
        val output = outlineStringLayouts(source, indexed = true)
        val expected = buildString {
            for (n in listOf(3, 1, 2)) {
                for (column in 0..2) {
                    append((0x4e00 + 100 * (n - 1)).toChar())
                    append((0x4e00 + 10 * n + column).toChar())
                }
            }
        }
        assertTrue("val data = \"$expected\"" in output)
        assertTrue("layout0(\"string:key3\", \"key3\", 0)" in output)
        assertTrue("layout0(\"string:key1\", \"key1\", 6)" in output)
        assertTrue("layout0(\"string:key2\", \"key2\", 12)" in output)
        assertEquals(1, output.lines().count { it.contains("= lazy {") })
        assertEquals(3, output.lines().count { it.startsWith("@delegate:ResourceContentHash") })
        languages.forEachIndexed { index, prefix ->
            assertTrue("layoutItem($prefix, data, start + ${2 * index}, ${100 + index - 0x4e00})" in output)
        }
        assertEquals(output, outlineStringLayouts(output, indexed = true))
    }

    @Test
    fun indexedLayoutAvoidsOverflowAndLeavesUnsupportedInitializersAlone() {
        val source = entry(1) + entry(2) + entry(3)
        val direct = outlineStringLayouts(source)
        for (text in listOf(
            source.replace("300, 30", "21092, 30"),
            source.replace("300, 30", "300, 20992"),
            source.replace("300, 30", "2147483648, 30"),
            source.replace("300, 30", "9223372036854775807, 30"),
        )) {
            assertEquals(outlineStringLayouts(text), outlineStringLayouts(text, indexed = true))
        }
        val boundary = source.replace("300, 30", "21091, 20991")
        assertTrue('\u9fff' in outlineStringLayouts(boundary, indexed = true))
        val unknown = source.replace("by lazy {", "by lazy(customLock) {")
        assertEquals(direct.replace("by lazy {", "by lazy(customLock) {"), outlineStringLayouts(unknown, indexed = true))
    }

    @Test
    fun wrappedInitializersAndDirectFallbackCanCoexist() {
        val wrapped = (entry(1) + entry(2) + entry(3)).replace("by lazy {", "by\n    lazy {")
        val alternate = languages.reversed()
        val outlier = entry(4, alternate).replace("400, 40", "2147483648, 40")
        val source = wrapped + outlier + entry(5, alternate) + entry(6, alternate)
        val output = outlineStringLayouts(source, indexed = true)
        assertTrue("by\n    layout0(\"string:key2\", \"key2\", 6)" in output)
        assertTrue("layout1(2147483648, 40, 401, 41, 402, 42)" in output)
        assertEquals(1, output.lines().count { it.startsWith("private fun layoutItem(") })
        assertEquals(3, output.lines().count { it.endsWith("by lazy {") })
    }

    @Test
    fun oversizedStringConstantsFallBackWithoutSplittingOrTruncatingRows() {
        // 228 x 48 pairs of three-byte code units exceeds the JVM constant limit.
        val wide = List(48) { languages.first() }
        val source = (1..228).joinToString("") { entry(it % 100, wide) }
        val direct = outlineStringLayouts(source)
        assertTrue("private fun layout0(" in direct)
        assertEquals(direct, outlineStringLayouts(source, indexed = true))
    }
}
