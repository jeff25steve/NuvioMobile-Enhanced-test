package com.nuvio.build

private val constructor = Regex("""      StringResource\("string:[A-Za-z0-9_]+", "[A-Za-z0-9_]+", setOf\(""")
private val item = Regex(
    """        ResourceItem\((setOf\((?:(?:Language|Script|Region)Qualifier\("[A-Za-z0-9-]+"\), )*\), """ +
        """"\$\{MD\}values[A-Za-z0-9+-]*/[A-Za-z0-9_-]+\.commonMain\.cvr"), ([0-9]+), ([0-9]+)\),""",
)

private data class Call(val start: Int, val ranges: String)

/**
 * Share only the constructor code. Each original lazy initializer still creates
 * fresh qualifiers, items and a standard ordered set, with no table or decoder.
 * The layout key includes every path, qualifier and position, in source order.
 */
internal fun outlineStringLayouts(source: String): String {
    if (!source.endsWith('\n') || '\r' in source || "private fun layout" in source) return source
    val lines = source.split('\n').toMutableList()
    val layouts = linkedMapOf<List<String>, MutableList<Call>>()
    for ((start, line) in lines.withIndex()) {
        if (!constructor.matches(line)) continue
        val layout = mutableListOf<String>()
        val ranges = StringBuilder()
        var cursor = start + 1
        while (cursor < lines.size) {
            val row = item.matchEntire(lines[cursor]) ?: break
            layout.add(row.groupValues[1])
            if (ranges.isNotEmpty()) ranges.append(", ")
            ranges.append(row.groupValues[2]).append(", ").append(row.groupValues[3])
            cursor++
        }
        // Two longs use four JVM parameter slots per row. Stay below the
        // 255-slot limit and avoid outlining trivial or unfamiliar shapes.
        if (layout.size in 3..48 && lines.getOrNull(cursor) == "      ))") {
            layouts.getOrPut(layout) { mutableListOf() }.add(Call(start, ranges.toString()))
        }
    }

    val omitted = BooleanArray(lines.size)
    val helpers = StringBuilder()
    var helperCount = 0
    for ((layout, calls) in layouts) {
        if (calls.size < 3) continue
        val name = "layout${helperCount++}"
        val args = layout.indices.joinToString { "a$it: Long, b$it: Long" }
        helpers.appendLine().appendLine("private fun $name($args): Set<ResourceItem> = setOf(")
        layout.forEachIndexed { index, prefix ->
            helpers.appendLine("    ResourceItem($prefix, a$index, b$index),")
        }
        helpers.appendLine(")")
        for ((start, ranges) in calls) {
            lines[start] = lines[start].removeSuffix("setOf(") + "$name($ranges))"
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
