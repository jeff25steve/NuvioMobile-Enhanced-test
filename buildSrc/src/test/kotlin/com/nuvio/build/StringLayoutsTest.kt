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

    private fun indexed(source: String) = outlineStringLayouts(source, indexed = true)

    private fun unpack(output: String): List<Int> {
        val data = output.substringAfter("\"\"\"").substringBefore("\"\"\"")
        var cursor = 0
        fun read(width: Int): Int {
            var value = 0
            repeat(width) { value = value * 90 + (data[cursor++] - '%') }
            return value
        }
        val addresses = Regex("""pageString\("[^"]+", (\d+), (\d+)\)""")
            .findAll(output).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
            .groupBy { it.first }
        return buildList {
            for ((order, rows) in addresses.toSortedMap()) {
                assertEquals(order, cursor)
                val width = read(1)
                add(width)
                repeat(width) { add(read(2)) }
                for ((_, start) in rows) {
                    assertEquals(start, cursor)
                    repeat(width) {
                        val range = read(4)
                        add(range / 2700)
                        add(range % 2700)
                    }
                }
            }
            assertEquals(data.length, cursor)
        }
    }

    @Test
    fun unqualifiedOnlyPageNeedsNoInferredQualifierType() {
        val single = entry(1, languages.take(1))
        assertEquals(single, indexed(single))
    }

    @Test
    fun pageDataIsPrintableAndCannotOpenAStringTemplate() {
        val source = entry(1) + entry(2) + entry(3)
        val output = indexed(source)
        val literal = output.substringAfter("\"\"\"").substringBefore("\"\"\"")
        assertTrue(literal.isNotEmpty() && literal.all { it in '%'..'~' })
        // A noncanonical ID cannot be reconstructed from the key.
        val alias = source.replace("string:key1", "string:alias")
        assertEquals(outlineStringLayouts(alias), indexed(alias))
    }

    @Test
    fun rejectLengthCarryBeforeItChangesTheOffset() {
        val source = entry(1) + entry(2) + entry(3)
        val valid = source.replace("300, 30", "300, 2699")
        assertEquals(listOf(200, 2699), unpack(indexed(valid)).takeLast(6).take(2))
        val overflow = source.replace("300, 30", "300, 2700")
        assertEquals(outlineStringLayouts(overflow), indexed(overflow))
    }

    @Test
    fun onePageReusesPathsButPreservesDifferentOrdersAndShortLayouts() {
        val source = entry(1) + entry(2, languages.reversed()) + entry(3, languages.take(1))
        val output = indexed(source)
        assertEquals(
            listOf(
                3, 0, 1, 2, 0, 10, 0, 11, 0, 12,
                3, 2, 1, 0, 98, 20, 100, 21, 102, 22,
                1, 0, 200, 30,
            ),
            unpack(output),
        )
        assertTrue("""pageString("key2", 19, 26)""" in output)
        assertTrue("""pageString("key3", 38, 41)""" in output)
        assertTrue("count == 1" in output)
        assertTrue("LinkedHashSet<ResourceItem>" in output)
    }

    @Test
    fun indexedLayoutSharesInitializerButKeepsOriginalIdHashAndOrderedRanges() {
        val source = entry(3) + entry(1) + entry(2)
        val output = indexed(source)
        val expected = buildList {
            addAll(listOf(3, 0, 1, 2)) // Width followed by ordered path indices.
            for (n in listOf(3, 1, 2)) {
                for (column in 0..2) {
                    add(100 * (n - 1))
                    add(10 * n + column)
                }
            }
        }
        assertEquals(expected, unpack(output))
        assertTrue("""pageString("key3", 0, 7)""" in output)
        assertTrue("""pageString("key1", 0, 19)""" in output)
        assertTrue("""pageString("key2", 0, 31)""" in output)
        assertEquals(1, output.lines().count { it.contains("= lazy {") })
        assertEquals(3, output.lines().count { it.startsWith("@delegate:ResourceContentHash") })
        languages.forEach { prefix ->
            assertTrue(output.lines().count { it.contains(prefix.substringAfterLast(", ")) } == 1)
        }
        assertEquals(output, indexed(output))
    }

    @Test
    fun indexedLayoutAvoidsOverflowAndLeavesUnsupportedInitializersAlone() {
        val source = entry(1) + entry(2) + entry(3)
        val direct = outlineStringLayouts(source)
        for (text in listOf(
            source.replace("300, 30", "24400, 30"),
            source.replace("300, 30", "2147483648, 30"),
            source.replace("300, 30", "9223372036854775807, 30"),
        )) {
            assertEquals(outlineStringLayouts(text), indexed(text))
        }
        val boundary = source.replace("300, 30", "24399, 2699")
        val output = indexed(boundary)
        assertTrue("~~~~" in output)
        assertEquals(listOf(24299, 2699), unpack(output).takeLast(6).take(2))
        val unknown = source.replace("by lazy {", "by lazy(customLock) {")
        assertEquals(direct.replace("by lazy {", "by lazy(customLock) {"), indexed(unknown))
    }

    @Test
    fun wrappedInitializersAndDirectFallbackCanCoexist() {
        val wrapped = (entry(1) + entry(2) + entry(3)).replace("by lazy {", "by\n    lazy {")
        val alternate = languages.reversed()
        val outlier = entry(4, alternate).replace("400, 40", "2147483648, 40")
        val source = wrapped + outlier + entry(5, alternate) + entry(6, alternate)
        val output = indexed(source)
        assertTrue("by\n    pageString(\"key2\", 0, 19)" in output)
        assertTrue("layout0(2147483648, 40, 401, 41, 402, 42)" in output)
        assertEquals(1, output.lines().count { it.startsWith("private fun pageItem(") })
        assertEquals(3, output.lines().count { it.endsWith("by lazy {") })
    }

    @Test
    fun oversizedStringConstantsFallBackWithoutSplittingOrTruncatingRows() {
        // 342 x 48 four-byte ranges exceeds the JVM constant limit.
        val wide = List(48) { languages.first() }
        val source = (1..342).joinToString("") { entry(it % 100, wide) }
        val direct = outlineStringLayouts(source)
        assertTrue("private fun layout0(" in direct)
        assertEquals(direct, indexed(source))
    }

    @Test
    fun onlySingleLanguageSetsCanBeSharedAcrossFilesInAPage() {
        val alternate = languages.map { it.replace("strings.commonMain", "extras.commonMain") }
        val source = entry(1) + entry(2, alternate) + entry(3)
        val output = indexed(source)
        val fields = output.lines().filter { it.startsWith("private val locale") }
        assertEquals(listOf("""private val locale0 = setOf(LanguageQualifier("fr"), )"""), fields)
        assertTrue("1, 4 -> locale0" in output)
        assertTrue("""2, 5 -> setOf(LanguageQualifier("zh"), ScriptQualifier("Hant"), )""" in output)
        assertTrue("""0 -> "${'$'}{MD}values/strings.commonMain.cvr"""" in output)
        assertTrue("""3 -> "${'$'}{MD}values/extras.commonMain.cvr"""" in output)
    }

    @Test
    fun excessivePathCountAndDistantOffsetsAcrossOrdersFallBackAsAPage() {
        val manyPaths = (1..43).joinToString("") {
            entry(it).replace("strings.commonMain", "file$it.commonMain")
        }
        assertEquals(manyPaths, indexed(manyPaths))
        val far = entry(1) + entry(2, languages.reversed()).replace("202, 22", "24400, 22")
        assertEquals(far, indexed(far))
    }

    private fun collected() = buildString {
        appendLine(entry(1))
        appendLine(entry(2, languages.reversed()).replace("by lazy {", "by\n    lazy {"))
        appendLine(entry(3))
        appendLine("@InternalResourceApi")
        appendLine("internal fun _collectCommonMainString0Resources(map: MutableMap<String, StringResource>) {")
        for (n in 1..3) appendLine("  map.put(\"key$n\", Res.string.key$n)")
        appendLine("}")
    }

    @Test
    fun collectorAndDelegatesShareSlotsInDeclarationOrderAcrossLayouts() {
        val source = collected()
        val output = indexed(source)
        assertTrue("private val pageEntries = Array(3) { pageString(it) }" in output)
        assertTrue("by pageEntries[0]" in output)
        assertTrue("by\n    pageEntries[1]" in output)
        assertTrue("by pageEntries[2]" in output)
        assertTrue("val keys = \"key1key2key3\"" in output)
        assertTrue("map.put(resource.key, resource)" in output)
        assertEquals(1, output.lines().count { "map.put(" in it })
        assertTrue("""private val qualifiers0 = arrayOf(LanguageQualifier("zh"), ScriptQualifier("Hant"), )""" in output)
        assertTrue("2 -> qualifiers0.toSet()" in output)
        val table = output.substringAfter("val index = \"\"\"").substringBefore("\"\"\"")
        fun read(pos: Int, size: Int) = table.substring(pos, pos + size).fold(0) { n, c -> n * 90 + (c - '%') }
        assertEquals(26, table.length)
        assertEquals(listOf(0, 4, 8, 12), (0..3).map { read(8 * it, 2) })
        assertEquals(listOf(0, 31, 0), (0..2).map { read(8 * it + 2, 3) })
        assertEquals(listOf(7, 38, 19), (0..2).map { read(8 * it + 5, 3) })
        assertEquals(output, indexed(output))
        assertTrue("pageEntries" !in outlineStringLayouts(source))
    }

    @Test
    fun acceptsEachObservedWrapButRejectsChangesToTheDelegate() {
        val source = collected()
        val declaration = "key1: StringResource by lazy {"
        for (split in listOf("key1:", "key1: StringResource", "key1: StringResource by")) {
            val wrapped = declaration.replace("$split ", "$split\n    ")
            assertTrue("pageEntries[0]" in indexed(source.replace(declaration, wrapped)))
        }
        assertTrue("pageEntries" !in indexed(source.replace(declaration, "key1: StringResource by lazy(lock) {")))
    }

    @Test
    fun onlyCompactCompleteMatchingCollectorsAndRepresentableKeys() {
        val source = collected()
        val put = """  map.put("key1", Res.string.key1)"""
        for (other in listOf(
            source.replace(put, ""),
            source.replace(put, "$put\n$put"),
            source.replace(put, put.replace("key1", "key3")),
            source.replace("val Res.string.key2", "val Res.string.renamed"),
            source.replace("@InternalResourceApi", "doSomething()\n@InternalResourceApi"),
            source.replace("string:key2", "string:alias"),
            source.replace("key1", "x".repeat(8100 - 8)),
        )) {
            val result = indexed(other)
            assertTrue("pageEntries" !in result)
            assertTrue(other.substringAfter("@InternalResourceApi") in result)
        }
        val boundary = indexed(source.replace("key1", "x".repeat(8099 - 8)))
        assertTrue("pageEntries" in boundary)
        assertTrue(boundary.substringAfter("val index = \"\"\"").substringBefore("\"\"\"").endsWith("~~"))
    }

    private fun packed(source: String) = outlineStringLayouts(source, indexed = true, packed = true)

    @Test
    fun shortAndWideRowsDecodeIndependentlyAndKeepTheSameOrder() {
        val source = collected().replace("100, 10", "100, 127").replace("200, 20", "200, 128")
        val output = packed(source)
        assertTrue("PageItems(Array(count)" in output)
        assertTrue("Array(3) { entry(it) }" in output)
        val index = output.substringAfter("val index = \"\"\"").substringBefore("\"\"\"")
        val data = output.substringAfter("val data = \"\"\"").substringBefore("\"\"\"")
        fun read(text: String, start: Int, width: Int) =
            text.substring(start, start + width).fold(0) { n, c -> n * 90 + (c - '%') }
        val offsets = listOf(100, 101, 102)
        for (i in 0..2) {
            val tag = read(index, i * 8 + 2, 3)
            val start = read(index, i * 8 + 5, 3)
            val width = 4 - tag % 2
            assertEquals(if (i == 1) 4 else 3, width)
            assertEquals(3, read(data, tag / 2, 1))
            for (j in 0..2) {
                val path = read(data, tag / 2 + 1 + j * 2, 2)
                val word = read(data, start + j * width, width)
                val scale = if (width == 3) 128 else 2700
                assertEquals(100 * (i + 1) + j, offsets[path] + word / scale)
                assertEquals(if (j == 0 && i < 2) 127 + i else 10 * (i + 1) + j, word % scale)
            }
        }
        assertEquals(output, packed(output))
    }

    @Test
    fun publicResourceAccessorsRetainAllThreeLayoutModesAndExactVisibility() {
        val source = collected()
        val public = source.replace("internal val Res.string.", "public val Res.string.")
        for ((indexed, packed) in listOf(false to false, true to false, true to true)) {
            val internalOutput = outlineStringLayouts(source, indexed, packed)
            val publicOutput = outlineStringLayouts(public, indexed, packed)
            assertEquals(internalOutput.replace("internal val Res.string.", "public val Res.string."), publicOutput)
            assertTrue("internal fun _collectCommonMainString0Resources" in publicOutput)
            assertEquals(publicOutput, outlineStringLayouts(publicOutput, indexed, packed))
        }
        assertTrue("PageItems(Array(count)" in packed(public))
        assertTrue("pageEntries" !in indexed(public.replace("public val Res.string.key2", "private val Res.string.key2")))
    }

    @Test
    fun shortWordLimitNeverWrapsOrReadsTheNextItem() {
        // With base 100, a delta of 5695 leaves room for sizes 0..39.
        for (size in listOf(39, 40)) {
            val output = packed(collected().replace("300, 30", "5795, $size"))
            val index = output.substringAfter("val index = \"\"\"").substringBefore("\"\"\"")
            val tag = index.substring(18, 21).fold(0) { n, c -> n * 90 + (c - '%') }
            assertEquals(if (size == 39) 1 else 0, tag % 2)
            if (size == 39) assertTrue("~~~" in output.substringAfter("val data = "))
        }
    }

    @Test
    fun repeatedPathsAndUnrecognizedCollectorsKeepTheIndexedImplementation() {
        val source = collected()
        for (other in listOf(
            source.replace(languages[1], languages[0]),
            source.replace("map.put", "custom.put"),
            source.replace("string:key1", "string:alias"),
            entry(1) + entry(2),
        )) assertEquals(indexed(other), packed(other))
    }
}
