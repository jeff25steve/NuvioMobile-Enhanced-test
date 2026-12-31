package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Reuses unchanged portions of the existing canonical download payload for an exact immutable
 * one-row replacement. Every caller still persists the complete payload on the same checkpoint.
 * Only one owner/snapshot is retained; no additional encoded row strings or source data.
 */
internal class DownloadPayloadProjection(
    private val encodeAll: (Collection<DownloadItem>) -> String,
    private val encodeRow: (DownloadItem) -> String,
    private val minRows: Int = 64,
    private val maxRows: Int = 2_048,
    // At most 1 MiB of UTF-16 characters, 1 MiB zeroed scratch and 16 KiB offsets.
    private val maxCharacters: Int = 524_288,
) {
    private class Snapshot(
        val owner: DownloadProfileOwner,
        val items: List<DownloadItem>,
        val payload: String,
        val offsets: IntArray,
    )

    private val lock = SynchronizedObject()
    private var revision = 0L
    private var cached: Snapshot? = null
    private var projectionOwner: DownloadProfileOwner? = null
    private var scratch: CharArray? = null

    fun clear() = synchronized(lock) { clearLocked() }

    /** Retire an admitted owner without evicting an unrelated owner's projection. */
    fun clearForOwner(owner: DownloadProfileOwner) = synchronized(lock) {
        if (projectionOwner == owner) clearLocked()
    }

    private fun clearLocked() {
        cached = null
        scratch = null
        projectionOwner = null
        revision++
    }

    fun persistReplacement(
        owner: DownloadProfileOwner,
        before: List<DownloadItem>,
        after: List<DownloadItem>,
        isCurrent: () -> Boolean,
        persist: (String) -> Unit,
    ) {
        if (!isCurrent()) {
            synchronized(lock) {
                if (projectionOwner == owner && (cached == null || cached?.items === before)) clearLocked()
            }
            persist(encodeAll(after))
            return
        }
        val (previous, admittedRevision) = synchronized(lock) {
            val current = cached
            if (projectionOwner != owner || (current != null && current.items !== before)) {
                clearLocked()
                projectionOwner = owner
            }
            cached to revision
        }
        val replacement = previous?.let { replaceOne(it, after, admittedRevision) }
        val payload = replacement?.payload ?: encodeAll(after)
        persist(payload)
        val stillCurrent = isCurrent()
        val snapshot = if (stillCurrent) replacement ?: indexCanonicalPayload(owner, after, payload) else null
        synchronized(lock) {
            // A reentrant owner switch, cancellation or another publication must not retain
            // this older owner/snapshot, even if its persistence callback succeeded.
            if (revision == admittedRevision) {
                if (!stillCurrent) {
                    clearLocked()
                } else {
                    cached = snapshot
                    if (snapshot == null) projectionOwner = null
                    if (replacement == null) scratch = null
                    revision++
                }
            }
        }
    }

    private fun replaceOne(previous: Snapshot, after: List<DownloadItem>, admittedRevision: Long): Snapshot? {
        val before = previous.items
        if (before.size != after.size) return null
        var changedIndex = -1
        for (index in before.indices) {
            if (before[index] === after[index]) continue
            if (changedIndex >= 0) return null
            changedIndex = index
        }
        if (changedIndex < 0) return null

        val start = previous.offsets[2 * changedIndex]
        val end = previous.offsets[2 * changedIndex + 1]
        val row = encodeRow(after[changedIndex])
        val delta = row.length - (end - start)
        val length = previous.payload.length.toLong() + delta
        if (length !in 0L..maxCharacters.toLong()) return null
        val payload = splice(previous.payload, start, end, row, length.toInt(), admittedRevision) ?: return null
        val offsets = previous.offsets.copyOf()
        for (index in (2 * changedIndex + 1) until offsets.size) {
            offsets[index] += delta
        }
        return Snapshot(previous.owner, after, payload, offsets)
    }

    // The scratch never retains payload text between calls: the used characters are always
    // wiped, and owner/structural/cancel clearing drops the bounded buffer entirely.
    private fun splice(
        old: String,
        start: Int,
        end: Int,
        row: String,
        length: Int,
        admittedRevision: Long,
    ): String? = synchronized(lock) {
        if (revision != admittedRevision) return@synchronized null
        val buffer = scratch?.takeIf { it.size >= length } ?: CharArray(
            minOf(maxCharacters.toLong(), length.toLong() + 256L).toInt(),
        ).also { scratch = it }
        try {
            var destination = 0
            for (index in 0 until start) buffer[destination++] = old[index]
            for (character in row) buffer[destination++] = character
            for (index in end until old.length) buffer[destination++] = old[index]
            buffer.concatToString(0, length)
        } finally {
            buffer.fill('\u0000', 0, length)
        }
    }

    /**
     * Index only the canonical compact object/array envelope. Strings can include escaped quote,
     * backslash, bracket and brace characters. Any unknown envelope falls back to full encoding.
     * This indexes an already encoded payload; it is not a deserializer of untrusted input.
     */
    private fun indexCanonicalPayload(
        owner: DownloadProfileOwner,
        items: List<DownloadItem>,
        payload: String,
    ): Snapshot? {
        if (items.size !in minRows..maxRows || payload.length > maxCharacters ||
            !payload.startsWith(PREFIX) || !payload.endsWith(SUFFIX)
        ) return null
        val offsets = IntArray(items.size * 2)
        var cursor = PREFIX.length
        val limit = payload.length - SUFFIX.length
        for (index in items.indices) {
            if (cursor >= limit || payload[cursor] != '{') return null
            offsets[index * 2] = cursor
            var depth = 0
            var quoted = false
            var escaped = false
            do {
                if (cursor >= limit) return null
                val character = payload[cursor++]
                if (quoted) {
                    if (escaped) escaped = false
                    else if (character == '\\') escaped = true
                    else if (character == '"') quoted = false
                } else {
                    when (character) {
                        '"' -> quoted = true
                        '{', '[' -> depth++
                        '}', ']' -> depth--
                    }
                }
            } while (depth > 0)
            if (depth != 0 || quoted || escaped || payload[cursor - 1] != '}') return null
            offsets[index * 2 + 1] = cursor
            if (index != items.lastIndex) {
                if (cursor >= limit || payload[cursor++] != ',') return null
            }
        }
        if (cursor != limit) return null
        return Snapshot(owner, items, payload, offsets)
    }

    private companion object {
        const val PREFIX = "{\"items\":["
        const val SUFFIX = "]}"
    }
}

/** Progress updates cannot change membership, ownership, or any voice-search metadata field. */
internal fun isDownloadProgressOnlyChange(before: DownloadItem, after: DownloadItem): Boolean =
    before.status == DownloadStatus.Downloading && before.copy(
        downloadedBytes = after.downloadedBytes,
        totalBytes = after.totalBytes,
        updatedAtEpochMs = after.updatedAtEpochMs,
        errorMessage = after.errorMessage,
    ) == after
