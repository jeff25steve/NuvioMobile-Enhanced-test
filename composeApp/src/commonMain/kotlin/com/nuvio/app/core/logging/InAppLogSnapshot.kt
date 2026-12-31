package com.nuvio.app.core.logging

import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val LOG_CHUNK_SIZE = 64

/**
 * Immutable bounded log window shared by both StateFlow views. Appending copies
 * only the small directory, tail block and (when full) head block. O(1) indexed
 * access keeps the existing viewer/filter list contract. No caller can mutate
 * or retain evicted entries through the current snapshot.
 */
internal class InAppLogSnapshot private constructor(
    private val chunks: List<Array<InAppLogEntry?>>,
    private val headOffset: Int,
    override val size: Int,
    private val trailingEqualCount: Int,
) : AbstractList<InAppLogEntry>(), RandomAccess {
    override fun get(index: Int): InAppLogEntry {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("index=$index, size=$size")
        val absolute = headOffset + index
        return checkNotNull(chunks[absolute / LOG_CHUNK_SIZE][absolute % LOG_CHUNK_SIZE])
    }

    fun append(entry: InAppLogEntry, limit: Int): InAppLogSnapshot {
        require(limit > 0 && size <= limit)
        val sameTail = size > 0 && get(size - 1) == entry
        // At capacity, appending an equal entry to an entirely uniform
        // window cannot change its List value; StateFlow already conflates it.
        if (size == limit && sameTail && trailingEqualCount == size) return this
        val nextTailCount = if (sameTail) minOf(trailingEqualCount + 1, limit) else 1
        val next = chunks.toMutableList()
        val end = (headOffset + size) % LOG_CHUNK_SIZE
        if (end == 0) {
            next.add(arrayOfNulls<InAppLogEntry>(LOG_CHUNK_SIZE).also { it[0] = entry })
        } else {
            next[next.lastIndex] = next.last().copyOf().also { it[end] = entry }
        }
        var offset = headOffset
        if (size == limit) {
            if (offset == LOG_CHUNK_SIZE - 1) {
                next.removeAt(0)
                offset = 0
            } else {
                // Do not hold an evicted diagnostic entry through the latest
                // snapshot. Retained older immutable snapshots remain valid.
                next[0] = next[0].copyOf().also { it[offset] = null }
                offset++
            }
        }
        return InAppLogSnapshot(next, offset, minOf(size + 1, limit), nextTailCount)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        // These are exact derived properties of List contents, not hashes.
        // Equal lists must share both; near-uniform advancing log windows
        // can reject equality without scanning a long identical prefix.
        if (other is InAppLogSnapshot && (size != other.size ||
                trailingEqualCount != other.trailingEqualCount ||
                (size > 0 && get(size - 1) != other[other.size - 1]))) return false
        return super.equals(other)
    }

    override fun hashCode(): Int = super.hashCode()

    companion object {
        val Empty = InAppLogSnapshot(emptyList(), 0, 0, 0)
    }
}

private class InAppLogLineView(private val entries: List<InAppLogEntry>) :
    AbstractList<String>(), RandomAccess {
    override val size: Int get() = entries.size
    override fun get(index: Int): String = entries[index].line
}

/**
 * Backward-compatible StateFlow text projection, with one authoritative source.
 * No sharing scope, background job, or eager line-list allocation per append.
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class InAppLogLinesStateFlow(private val source: StateFlow<List<InAppLogEntry>>) :
    StateFlow<List<String>> {
    override val value: List<String> get() = InAppLogLineView(source.value)
    override val replayCache: List<List<String>> get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<List<String>>): Nothing {
        source.map<List<InAppLogEntry>, List<String>> { InAppLogLineView(it) }
            .distinctUntilChanged().collect(collector)
        error("Authoritative StateFlow unexpectedly completed")
    }
}
