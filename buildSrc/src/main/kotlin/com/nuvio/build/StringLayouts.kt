package com.nuvio.build

private val constructor = Regex("""      StringResource\("string:([A-Za-z0-9_]+)", "([A-Za-z0-9_]+)", setOf\(""")
private val item = Regex(
    """        ResourceItem\((setOf\((?:(?:Language|Script|Region)Qualifier\("[A-Za-z0-9-]+"\), )*\), """ +
        """"\$\{MD\}values[A-Za-z0-9+-]*/[A-Za-z0-9_-]+\.commonMain\.cvr"), ([0-9]+), ([0-9]+)\),""",
)

private data class Call(val start: Int, val id: String, val key: String, val ranges: List<String>)

// Printable ASCII from '%' to '~' is safe inside a raw Kotlin string. Each
// digit takes one modified UTF-8 byte in both class files and DEX. Four digits
// hold 24,300 possible offset deltas times 2,700 possible lengths.
private const val FIRST = 37
private const val RADIX = 90
private const val SIZES = 2700
private const val DELTAS = RADIX * RADIX * RADIX * RADIX / SIZES

private fun StringBuilder.writePair(value: Int) {
    append((FIRST + value / RADIX).toChar()).append((FIRST + value % RADIX).toChar())
}

private data class Column(val index: Int, var minimum: Int)
private data class Address(val order: Int, val start: Int)
private data class Page(val columns: Map<String, Column>, val data: String, val addresses: Map<Int, Address>)

private fun indexPage(layouts: Map<List<String>, List<Call>>, lines: List<String>): Page? {
    val columns = linkedMapOf<String, Column>()
    val rows = linkedMapOf<List<String>, List<Pair<Call, List<Int>>>>()
    var units = 0
    // First pass finds a base for each (ordered qualifier set, path) pair.
    // Leave custom delegates and ranges outside Int on the direct path.
    for ((layout, calls) in layouts) {
        val width = layout.size
        val parsed = calls.mapNotNull { call ->
            // The initializer can derive only canonical IDs from a key.
            if (call.id != call.key) return@mapNotNull null
            val before = lines.getOrNull(call.start - 1) ?: return@mapNotNull null
            if (!before.endsWith("by lazy {") && before != "    lazy {") return@mapNotNull null
            if (lines.getOrNull(call.start + width + 2) != "    }") return@mapNotNull null
            call to call.ranges.map { it.toIntOrNull() ?: return@mapNotNull null }
        }
        if (parsed.size != calls.size) continue
        // Every order and each (offset, length) pair must fit one JVM string.
        units += 1 + 2 * width + 4 * width * calls.size
        if (units > 65535) return null
        rows[layout] = parsed
        layout.forEachIndexed { index, prefix ->
            val min = parsed.minOf { it.second[2 * index] }
            val column = columns.getOrPut(prefix) { Column(columns.size, min) }
            column.minimum = minOf(column.minimum, min)
        }
    }
    // Bound the generated dispatcher even if the generator changes page size.
    if (columns.size !in 1..128) return null
    // An empty set alone cannot infer a qualifier type outside ResourceItem.
    if (columns.keys.all { it.startsWith("setOf(), ") }) return null

    // Store each order once. A getter points straight to its order and its
    // numeric row, without scanning or reconstructing any preceding keys.
    val data = StringBuilder(units)
    val addresses = mutableMapOf<Int, Address>()
    for ((layout, calls) in rows) {
        val order = data.length
        val paths = layout.map { columns.getValue(it) }
        data.append((FIRST + paths.size).toChar())
        for (path in paths) data.writePair(path.index)
        for ((call, ranges) in calls) {
            addresses[call.start] = Address(order, data.length)
            for ((i, path) in paths.withIndex()) {
                val delta = ranges[2 * i] - path.minimum
                val length = ranges[2 * i + 1]
                if (delta >= DELTAS || length >= SIZES) return null
                val range = delta * SIZES + length
                data.writePair(range / (RADIX * RADIX))
                data.writePair(range % (RADIX * RADIX))
            }
        }
    }
    return Page(columns, data.toString(), addresses)
}

private val singleLanguage = Regex("""setOf\(LanguageQualifier\("[A-Za-z0-9-]+"\), \)""")

private fun StringBuilder.appendPage(page: Page) {
    // The pinned item grammar ends in a quoted asset path containing no commas.
    val cases = linkedMapOf<String, MutableList<Int>>()
    val locales = linkedMapOf<String, String>()
    for ((prefix, column) in page.columns) {
        val qualifiers = prefix.substringBeforeLast(", ")
        // Kotlin/JVM setOf(value) is Collections.singleton. Multi-qualifier
        // sets can have a mutable backing collection and must stay per item.
        val expression = if (singleLanguage.matches(qualifiers)) {
            locales.getOrPut(qualifiers) { "locale${locales.size}" }
        } else qualifiers
        cases.getOrPut(expression) { mutableListOf() }.add(column.index)
    }
    for ((source, name) in locales) appendLine().appendLine("private val $name = $source")
    // Decode the range before the two switches to keep their results out of
    // the arithmetic's live registers. Remove all four character biases at once.
    val bias = FIRST * (RADIX * RADIX * RADIX + RADIX * RADIX + RADIX + 1)
    val literal = "\"\"\"${page.data}\"\"\""
    val offsets = page.columns.values.joinToString { it.minimum.toString() }
    appendLine().appendLine("private val pageOffsets = intArrayOf($offsets)")
    appendLine("""
private fun pageItem(data: String, tag: Int, pos: Int): ResourceItem {
    val range = ((data[pos].code * $RADIX + data[pos + 1].code) * $RADIX + data[pos + 2].code) * $RADIX + data[pos + 3].code - $bias
    val index = data[tag].code * $RADIX + data[tag + 1].code - ${FIRST * (RADIX + 1)}
    val qualifiers = when (index) {""")
    for ((source, indices) in cases) appendLine("        ${indices.joinToString()} -> $source")
    // A String array forces a large filled-new-array/range at class initialization.
    appendLine("""        else -> error("Invalid resource path")
    }
    val path = when (index) {""")
    for ((prefix, column) in page.columns) {
        appendLine("        ${column.index} -> ${prefix.substringAfterLast(", ")}")
    }
    appendLine("""        else -> error("Invalid resource path")
    }
    return ResourceItem(qualifiers, path, (pageOffsets[index] + range / $SIZES).toLong(), (range % $SIZES).toLong())
}

private fun pageString(key: String, order: Int, start: Int): Lazy<StringResource> = lazy {
    val data = $literal
    val count = data[order].code - $FIRST
    val items = if (count == 1) setOf(pageItem(data, order + 1, start)) else {
        val result = LinkedHashSet<ResourceItem>(count * 4 / 3 + 1)
        for (i in 0 until count) result.add(pageItem(data, order + 1 + 2 * i, start + 4 * i))
        result
    }
    StringResource("string:${'$'}key", key, items)
}""")
}

/**
 * Each getter retains its own lazy delegate and fresh, ordered resources.
 * The layout key includes every path, qualifier and position in source order.
 * Indexed mode compiles one lazy initializer per file and shares only immutable language sets.
 */
internal fun outlineStringLayouts(source: String, indexed: Boolean = false): String {
    if (!source.endsWith('\n') || '\r' in source) return source
    if ("private fun layout" in source || "private fun pageString" in source) return source
    val lines = source.split('\n').toMutableList()
    val layouts = linkedMapOf<List<String>, MutableList<Call>>()
    for ((start, line) in lines.withIndex()) {
        val header = constructor.matchEntire(line) ?: continue
        val layout = mutableListOf<String>()
        val ranges = mutableListOf<String>()
        var cursor = start + 1
        while (cursor < lines.size) {
            val row = item.matchEntire(lines[cursor]) ?: break
            layout.add(row.groupValues[1])
            ranges.add(row.groupValues[2])
            ranges.add(row.groupValues[3])
            cursor++
        }
        // Two longs use four JVM parameter slots per row in the direct fallback.
        if (layout.size in 1..48 && lines.getOrNull(cursor) == "      ))") {
            layouts.getOrPut(layout) { mutableListOf() }.add(Call(start, header.groupValues[1], header.groupValues[2], ranges))
        }
    }

    val omitted = BooleanArray(lines.size)
    val helpers = StringBuilder()
    var helperCount = 0
    val page = if (indexed) indexPage(layouts, lines) else null
    if (page != null) helpers.appendPage(page)
    for ((layout, calls) in layouts) {
        val inPage = page != null && calls.first().start in page.addresses
        if (!inPage && (calls.size < 3 || layout.size < 3)) continue
        val name = "layout$helperCount"
        if (!inPage) {
            helperCount++
            val args = layout.indices.joinToString { "a$it: Long, b$it: Long" }
            helpers.appendLine().appendLine("private fun $name($args): Set<ResourceItem> = setOf(")
            layout.forEachIndexed { index, prefix ->
                helpers.appendLine("    ResourceItem($prefix, a$index, b$index),")
            }
            helpers.appendLine(")")
        }
        for (call in calls) {
            val start = call.start
            val address = page?.addresses?.get(start)
            if (address != null) {
                val args = "\"${call.key}\", ${address.order}, ${address.start}"
                lines[start - 1] = lines[start - 1].removeSuffix("lazy {") + "pageString($args)"
                omitted[start] = true
                omitted[start + layout.size + 2] = true
            } else {
                lines[start] = lines[start].removeSuffix("setOf(") + "$name(${call.ranges.joinToString()}))"
            }
            for (index in start + 1..start + layout.size + 1) omitted[index] = true
        }
    }
    if (helpers.isEmpty()) return source
    return buildString {
        for (index in lines.indices) {
            if (!omitted[index] && index != lines.lastIndex) appendLine(lines[index])
        }
        append(helpers)
    }
}
