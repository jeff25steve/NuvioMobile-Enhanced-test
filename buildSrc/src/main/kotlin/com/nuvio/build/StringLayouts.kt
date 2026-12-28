package com.nuvio.build

private val constructor = Regex("""      StringResource\(("string:[A-Za-z0-9_]+", "[A-Za-z0-9_]+"), setOf\(""")
private val item = Regex(
    """        ResourceItem\((setOf\((?:(?:Language|Script|Region)Qualifier\("[A-Za-z0-9-]+"\), )*\), """ +
        """"\$\{MD\}values[A-Za-z0-9+-]*/[A-Za-z0-9_-]+\.commonMain\.cvr"), ([0-9]+), ([0-9]+)\),""",
)

private data class Call(val start: Int, val ids: String, val ranges: List<String>)

// A contiguous BMP interval without quotes, escapes, interpolation, controls
// or surrogate pairs. Each code unit occupies exactly three modified UTF-8 bytes.
private const val FIRST = 0x4e00
private const val LIMIT = 0x9fff - FIRST
private data class Table(val data: String, val offsets: IntArray)

private fun indexRanges(calls: List<Call>, width: Int, lines: List<String>): Table? {
    // Stay within the JVM constant pool's 65,535-byte limit. Only replace
    // ordinary lazy initializers, never a custom delegate or extra statements.
    if (calls.size > 65535 / (6 * width)) return null
    for (call in calls) {
        val before = lines.getOrNull(call.start - 1) ?: return null
        if (!before.endsWith("by lazy {") && before != "    lazy {") return null
        if (lines.getOrNull(call.start + width + 2) != "    }") return null
    }
    val rows = calls.map { call -> call.ranges.map { it.toIntOrNull() ?: return null } }
    val offsets = IntArray(width) { i -> rows.minOf { it[2 * i] } }
    val data = StringBuilder()
    for (row in rows) {
        for (i in offsets.indices) {
            val delta = row[2 * i] - offsets[i]
            val length = row[2 * i + 1]
            if (delta > LIMIT || length > LIMIT) return null
            data.append((FIRST + delta).toChar()).append((FIRST + length).toChar())
        }
    }
    return Table(data.toString(), offsets)
}

/**
 * Each getter retains its own lazy delegate and fresh, ordered resources.
 * The layout key includes every path, qualifier and position in source order.
 * Indexed mode moves only repeated initializer code and its numeric literals.
 */
internal fun outlineStringLayouts(source: String, indexed: Boolean = false): String {
    if (!source.endsWith('\n') || '\r' in source || "private fun layout" in source) return source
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
        if (layout.size in 3..48 && lines.getOrNull(cursor) == "      ))") {
            layouts.getOrPut(layout) { mutableListOf() }.add(Call(start, header.groupValues[1], ranges))
        }
    }

    val omitted = BooleanArray(lines.size)
    val helpers = StringBuilder()
    var helperCount = 0
    var hasTable = false
    for ((layout, calls) in layouts) {
        if (calls.size < 3) continue
        val name = "layout${helperCount++}"
        val table = if (indexed) indexRanges(calls, layout.size, lines) else null
        if (table != null) {
            hasTable = true
            helpers.appendLine().appendLine("private fun $name(id: String, key: String, start: Int): Lazy<StringResource> = lazy {")
            helpers.appendLine("    val data = \"${table.data}\"")
            helpers.appendLine("    StringResource(id, key, setOf(")
            layout.forEachIndexed { index, prefix ->
                helpers.appendLine("        layoutItem($prefix, data, start + ${2 * index}, ${table.offsets[index] - FIRST}),")
            }
            helpers.appendLine("    ))").appendLine("}")
        } else {
            val args = layout.indices.joinToString { "a$it: Long, b$it: Long" }
            helpers.appendLine().appendLine("private fun $name($args): Set<ResourceItem> = setOf(")
            layout.forEachIndexed { index, prefix ->
                helpers.appendLine("    ResourceItem($prefix, a$index, b$index),")
            }
            helpers.appendLine(")")
        }
        for ((ordinal, call) in calls.withIndex()) {
            val start = call.start
            if (table != null) {
                val slot = ordinal * 2 * layout.size
                lines[start - 1] = lines[start - 1].removeSuffix("lazy {") + "$name(${call.ids}, $slot)"
                omitted[start] = true
                omitted[start + layout.size + 2] = true
            } else {
                lines[start] = lines[start].removeSuffix("setOf(") + "$name(${call.ranges.joinToString()}))"
            }
            for (index in start + 1..start + layout.size + 1) omitted[index] = true
        }
    }
    if (helpers.isEmpty()) return source
    if (hasTable) {
        helpers.appendLine().appendLine("private fun layoutItem(qualifiers: Set<org.jetbrains.compose.resources.Qualifier>, path: String, data: String, position: Int, base: Int) =")
        helpers.appendLine("    ResourceItem(qualifiers, path, (data[position].code + base).toLong(), (data[position + 1].code - $FIRST).toLong())")
    }
    return buildString {
        for (index in lines.indices) {
            if (!omitted[index] && index != lines.lastIndex) appendLine(lines[index])
        }
        append(helpers)
    }
}
