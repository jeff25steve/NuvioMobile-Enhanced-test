package com.nuvio.app.features.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nuvio.app.features.downloads.parseDownloadContentRange

/**
 * Calculates the OpenSubtitles file hash for a video stream.
 *
 * Algorithm: `hash = fileSize + sum(first 64 KB as longs LE) + sum(last 64 KB as longs LE)`
 *
 * @see <a href="https://trac.opensubtitles.org/projects/opensubtitles/wiki/HashSourceCodes">
 *     OpenSubtitles hash algorithm</a>
 */
internal object OpenSubtitlesHasher {

    private const val CHUNK_SIZE = 65536L // 64 KB
    private const val LONG_SIZE = 8
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000

    data class Result(val hash: String, val fileSize: Long)

    suspend fun compute(
        url: String,
        headers: Map<String, String>,
    ): Result? = withContext(Dispatchers.IO) {
        try {
            val fileSize = getContentLength(url, headers) ?: return@withContext null
            if (fileSize < CHUNK_SIZE * 2) return@withContext null

            val headSum = readChunkSum(url, headers, offset = 0, fileSize = fileSize)
                ?: return@withContext null
            val tailSum = readChunkSum(url, headers, offset = fileSize - CHUNK_SIZE, fileSize = fileSize)
                ?: return@withContext null

            Result(
                hash = "%016x".format(fileSize + headSum + tailSum),
                fileSize = fileSize,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun getContentLength(url: String, headers: Map<String, String>): Long? {
        val connection = PlayerPlaybackNetworking.openConnection(
            url = url,
            headers = headers,
            method = "HEAD",
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
        )
        return try {
            val code = connection.responseCode
            if (code !in 200..299) return null
            val acceptRanges = connection.getHeaderField("Accept-Ranges")
            if (acceptRanges.equals("none", ignoreCase = true)) return null
            val len = connection.getHeaderField("Content-Length")?.toLongOrNull()
                ?: connection.contentLengthLong.takeIf { it >= 0L }
            if (len != null && len > 0) len else null
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Reads exactly [CHUNK_SIZE] bytes from a range request and returns the LE-long sum,
     * or `null` when the server did not honour the range, the read was short, or an
     * I/O error occurred.
     */
    private fun readChunkSum(
        url: String,
        headers: Map<String, String>,
        offset: Long,
        fileSize: Long,
    ): Long? {
        val connection = PlayerPlaybackNetworking.openConnection(
            url = url,
            headers = headers,
            method = "GET",
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
            range = "bytes=$offset-${offset + CHUNK_SIZE - 1}",
        )
        return try {
            val code = connection.responseCode
            if (code != 206) return null
            val range = connection.getHeaderField("Content-Range")
                ?.let(::parseDownloadContentRange) ?: return null
            if (range.firstByte != offset || range.byteCount != CHUNK_SIZE) return null
            if (range.completeLength != null && range.completeLength != fileSize) return null

            connection.inputStream.buffered().use { stream ->
                val buf = ByteArray(LONG_SIZE)
                var sum = 0L
                repeat((CHUNK_SIZE / LONG_SIZE).toInt()) {
                    var read = 0
                    while (read < LONG_SIZE) {
                        val n = stream.read(buf, read, LONG_SIZE - read)
                        if (n <= 0) return null
                        read += n
                    }
                    sum += buf.toLongLE()
                }
                sum
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    internal fun ByteArray.toLongLE(): Long {
        var v = 0L
        for (i in 0 until LONG_SIZE) v = v or ((this[i].toLong() and 0xFF) shl (i * 8))
        return v
    }
}
