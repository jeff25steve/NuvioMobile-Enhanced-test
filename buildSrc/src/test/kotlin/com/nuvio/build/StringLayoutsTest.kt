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
}
