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
) : AbstractList<InAppLogEntry>(), RandomAccess {
    override fun get(index: Int): InAppLogEntry {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("index=$index, size=$size")
        val absolute = headOffset + index
        return checkNotNull(chunks[absolute / LOG_CHUNK_SIZE][absolute % LOG_CHUNK_SIZE])
    }

    fun append(entry: InAppLogEntry, limit: Int): InAppLogSnapshot {
        require(limit > 0 && size <= limit)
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
        return InAppLogSnapshot(next, offset, minOf(size + 1, limit))
    }

    companion object {
        val Empty = InAppLogSnapshot(emptyList(), 0, 0)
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
