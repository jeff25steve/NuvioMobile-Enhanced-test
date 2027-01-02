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
private const val SHORT_SIZES = 128
private const val SIZES = 2700
private const val DELTAS = RADIX * RADIX * RADIX * RADIX / SIZES

private fun StringBuilder.writePair(value: Int) {
    append((FIRST + value / RADIX).toChar()).append((FIRST + value % RADIX).toChar())
}

private data class Column(val index: Int, var minimum: Int)
private data class Address(val order: Int, val start: Int)
private data class Page(val columns: Map<String, Column>, val data: String, val addresses: Map<Int, Address>)

private fun indexPage(layouts: Map<List<String>, List<Call>>, lines: List<String>, packed: Boolean): Page? {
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
            // The low bit of the order address tags a whole row. Even the
            // largest tagged address (2 * 65535 + 1) fits three digits.
            val short = packed && paths.indices.all { i ->
                val delta = ranges[2 * i] - paths[i].minimum
                val size = ranges[2 * i + 1]
                size < SHORT_SIZES && delta.toLong() * SHORT_SIZES + size < RADIX * RADIX * RADIX
            }
            val tag = if (packed) 2 * order + (if (short) 1 else 0) else order
            addresses[call.start] = Address(tag, data.length)
            for ((i, path) in paths.withIndex()) {
                val delta = ranges[2 * i] - path.minimum
                val length = ranges[2 * i + 1]
                if (delta >= DELTAS || length >= SIZES) return null
                if (short) {
                    data.writeTriple(delta * SHORT_SIZES + length)
                } else {
                    val range = delta * SIZES + length
                    data.writePair(range / (RADIX * RADIX))
                    data.writePair(range % (RADIX * RADIX))
                }
            }
        }
    }
    return Page(columns, data.toString(), addresses)
}

private val singleLanguage = Regex("""setOf\(LanguageQualifier\("[A-Za-z0-9-]+"\), \)""")

private val contentHash = Regex("""@delegate:ResourceContentHash\(-?[0-9_]+\)""")
private val collector = Regex(
    """internal fun _collectCommonMainString[0-9]+Resources\(map: MutableMap<String, StringResource>\) \{""",
)

private data class Slots(val byLine: Map<Int, Int>, val index: String, val keys: String)

private fun StringBuilder.writeTriple(value: Int) {
    append((FIRST + value / (RADIX * RADIX)).toChar())
    writePair(value % (RADIX * RADIX))
}

// A single array can serve both the delegates and the collector only when
// the collector visits every property exactly once, in declaration order.
private fun compactCollector(
    page: Page,
    layouts: Map<List<String>, List<Call>>,
    lines: MutableList<String>,
    omitted: BooleanArray,
    packed: Boolean,
): Slots? {
    val calls = layouts.values.flatten().sortedBy { it.start }
    if (calls.size !in 1..100 || calls.size != page.addresses.size) return null
    val first = lines.indexOfFirst(contentHash::matches)
    if (first < 0 || lines.take(first).any { "pageEntries" in it }) return null
    var cursor = first
    fun consume(line: String): Boolean = lines.getOrNull(cursor++) == line

    val slots = mutableMapOf<Int, Int>()
    val index = StringBuilder()
    val keys = StringBuilder()
    for ((slot, call) in calls.withIndex()) {
        if (!contentHash.matches(lines.getOrNull(cursor++) ?: return null)) return null
        // The stock public resource module changes only accessor visibility;
        // the pinned Compose generator keeps its per-page collector internal.
        val declaration = lines.getOrNull(cursor++) ?: return null
        val visibility = when {
            declaration.startsWith("internal val ") -> "internal"
            declaration.startsWith("public val ") -> "public"
            else -> return null
        }
        val property = "$visibility val Res.string.${call.key}:"
        when (declaration) {
            "$property StringResource by lazy {" -> Unit
            "$property StringResource by" -> if (!consume("    lazy {")) return null
            "$property StringResource" -> if (!consume("    by lazy {")) return null
            property -> if (!consume("    StringResource by lazy {")) return null
            else -> return null
        }
        if (cursor != call.start) return null
        // The parser already checked the constructor, rows and both closing lines.
        cursor += call.ranges.size / 2 + 3
        if (!consume("")) return null

        // Two digits for a key boundary, then three each for the order and
        // row offsets in the <= 65,535 byte page. The next slot ends this key.
        if (call.key.length >= RADIX * RADIX - keys.length) return null
        val address = page.addresses.getValue(call.start)
        slots[call.start] = slot
        index.writePair(keys.length)
        index.writeTriple(address.order)
        index.writeTriple(address.start)
        keys.append(call.key)
    }
    index.writePair(keys.length)
    if (!consume("@InternalResourceApi") || !collector.matches(lines.getOrNull(cursor++) ?: return null)) return null
    val body = cursor
    for (call in calls) {
        if (!consume("  map.put(\"${call.key}\", Res.string.${call.key})")) return null
    }
    if (!consume("}") || cursor != lines.lastIndex) return null

    val factory = if (packed) "entry" else "pageString"
    lines[first] = "private val pageEntries = Array(${calls.size}) { $factory(it) }\n\n" + lines[first]
    lines[body] = """  for (entry in pageEntries) {
    val resource = entry.value
    map.put(resource.key, resource)
  }"""
    omitted.fill(true, body + 1, body + calls.size)
    return Slots(slots, index.toString(), keys.toString())
}

private fun StringBuilder.appendInitializer(slots: Slots?, packed: Boolean) {
    if (slots == null) {
        appendLine("private fun pageString(key: String, order: Int, start: Int): Lazy<StringResource> = lazy {")
        return
    }
    val pairBias = FIRST * (RADIX + 1)
    val tripleBias = pairBias * RADIX + FIRST
    val literal = "\"\"\"${slots.index}\"\"\""
    if (packed) {
        // One holder instead of a Lazy plus a captured lambda for every key.
        // Publish only after a successful decode. A failed read can retry.
        appendLine("""private fun entry(slot: Int): Lazy<StringResource> = object : Lazy<StringResource> {
    @kotlin.concurrent.Volatile private var cached: StringResource? = null
    override fun isInitialized() = cached != null
    override val value: StringResource
        get() = cached ?: initialize()

    @kotlin.jvm.Synchronized
    private fun initialize(): StringResource = cached ?: pageString(slot).also { cached = it }
}

private fun pageString(slot: Int): StringResource {""")
    } else {
        appendLine("private fun pageString(slot: Int): Lazy<StringResource> = lazy {")
    }
    val tag = if (packed) "packed" else "order"
    appendLine("""    val index = $literal
    val keys = "${slots.keys}"
    val i = 8 * slot
    val key = keys.substring(index[i].code * $RADIX + index[i + 1].code - $pairBias, index[i + 8].code * $RADIX + index[i + 9].code - $pairBias)
    val $tag = (index[i + 2].code * $RADIX + index[i + 3].code) * $RADIX + index[i + 4].code - $tripleBias""")
    if (packed) {
        appendLine("    val order = packed / 2")
        appendLine("    val width = 4 - packed % 2")
    }
    appendLine("""    val start = (index[i + 5].code * $RADIX + index[i + 6].code) * $RADIX + index[i + 7].code - $tripleBias""")
}

private fun StringBuilder.appendPage(page: Page, slots: Slots?, packed: Boolean) {
    // The pinned item grammar ends in a quoted asset path containing no commas.
    val cases = linkedMapOf<String, MutableList<Int>>()
    val locales = linkedMapOf<String, String>()
    val groups = linkedMapOf<String, String>()
    for ((prefix, column) in page.columns) {
        val qualifiers = prefix.substringBeforeLast(", ")
        // Share only immutable values. For compound qualifiers reuse the
        // vararg inputs but still construct a distinct ordered set per item.
        val expression = when {
            singleLanguage.matches(qualifiers) -> locales.getOrPut(qualifiers) { "locale${locales.size}" }
            slots != null && qualifiers.count { it == ',' } > 1 ->
                groups.getOrPut(qualifiers) { "qualifiers${groups.size}" } + ".toSet()"
            else -> qualifiers
        }
        cases.getOrPut(expression) { mutableListOf() }.add(column.index)
    }
    for ((source, name) in locales) appendLine().appendLine("private val $name = $source")
    for ((source, name) in groups) {
        appendLine().appendLine("private val $name = arrayOf${source.removePrefix("setOf")}")
    }
    // Decode the range before the two switches to keep their results out of
    // the arithmetic's live registers. Remove all four character biases at once.
    val bias = FIRST * (RADIX * RADIX * RADIX + RADIX * RADIX + RADIX + 1)
    val literal = "\"\"\"${page.data}\"\"\""
    val offsets = page.columns.values.joinToString { it.minimum.toString() }
    appendLine().appendLine("private val pageOffsets = intArrayOf($offsets)")
    val widthArg = if (packed) ", width: Int" else ""
    appendLine().appendLine("private fun pageItem(data: String, tag: Int, pos: Int$widthArg): ResourceItem {")
    if (packed) {
        val tripleBias = FIRST * (RADIX * RADIX + RADIX + 1)
        appendLine("""    val prefix = (data[pos].code * $RADIX + data[pos + 1].code) * $RADIX + data[pos + 2].code - $tripleBias
    val range = if (width == 3) (prefix / $SHORT_SIZES) * $SIZES + prefix % $SHORT_SIZES else prefix * $RADIX + data[pos + 3].code - $FIRST""")
    } else {
        appendLine("""    val range = ((data[pos].code * $RADIX + data[pos + 1].code) * $RADIX + data[pos + 2].code) * $RADIX + data[pos + 3].code - $bias""")
    }
    appendLine("""    val index = data[tag].code * $RADIX + data[tag + 1].code - ${FIRST * (RADIX + 1)}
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
""")
    appendInitializer(slots, packed)
    appendLine("""    val data = $literal
    val count = data[order].code - $FIRST""")
    if (packed) {
        appendLine("""    val items = if (count == 1) setOf(pageItem(data, order + 1, start, width)) else {
        PageItems(Array(count) { i -> pageItem(data, order + 1 + 2 * i, start + width * i, width) })
    }
    return StringResource("string:${'$'}key", key, items)
}""")
        return
    }
    appendLine("""    val items = if (count == 1) setOf(pageItem(data, order + 1, start)) else {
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
 * Indexed mode shares one lazy initializer per file and retains per-item compound sets.
 */
internal fun outlineStringLayouts(source: String, indexed: Boolean = false, packed: Boolean = false): String {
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
    // Distinct paths prove distinct ResourceItems for the array-backed set.
    // Keep setOf semantics if a future generator repeats or aliases a path.
    val usePacked = indexed && packed && layouts.keys.all { layout ->
        layout.distinctBy { it.substringAfterLast(", ") }.size == layout.size
    }
    val page = if (indexed) indexPage(layouts, lines, usePacked) else null
    val slots = page?.let { compactCollector(it, layouts, lines, omitted, usePacked) }
    if (usePacked && slots == null) return outlineStringLayouts(source, indexed = true)
    if (page != null) helpers.appendPage(page, slots, usePacked)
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
                val delegate = if (slots == null) {
                    "pageString(\"${call.key}\", ${address.order}, ${address.start})"
                } else {
                    "pageEntries[${slots.byLine.getValue(start)}]"
                }
                lines[start - 1] = lines[start - 1].removeSuffix("lazy {") + delegate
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
