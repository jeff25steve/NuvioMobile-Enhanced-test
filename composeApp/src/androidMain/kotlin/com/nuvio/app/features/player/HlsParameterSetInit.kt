package com.nuvio.app.features.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import java.io.InterruptedIOException
import okio.ByteString.Companion.toByteString

/**
 * Some HLS hosts cut H.264 transport streams so that only the first segment carries the SPS and
 * PPS, and every later segment opens straight on an IDR frame. Played from the start that works,
 * because the extractor keeps the parameters from segment 0. ExoPlayer starts a fresh extractor
 * whenever it jumps, on a seek or a resume from a saved position, and its H.264 reader drops every
 * sample until it has seen an SPS and a PPS. Audio carries on while video never gets a frame, so
 * playback sits in buffering for good.
 *
 * Such a playlist gets an EXT-X-MAP initialization segment built from segment 0: its PAT, its PMT
 * and one video PES holding only the SPS and PPS. ExoPlayer feeds the init segment into every fresh
 * extractor, so a segment from the middle starts with the parameters it needs. A playlist is only
 * changed when the second segment shows the problem, so well-formed streams are left alone.
 */
@OptIn(UnstableApi::class)
internal object HlsParameterSetInit {

    /** Most bytes read from the start of a segment. Reading normally stops far earlier, see [scanSegmentHead]. */
    const val SEGMENT_HEAD_BYTES = 64 * 1024

    private const val SEGMENT_HEAD_STEP_BYTES = 4 * 1024
    private const val TS_PACKET_SIZE = 188
    private const val TS_PAYLOAD_SIZE = TS_PACKET_SIZE - 4
    private const val TS_SYNC_BYTE = 0x47
    private const val PAT_PID = 0
    private const val NULL_PID = 0x1FFF
    private const val STREAM_TYPE_H264 = 0x1B
    private const val NAL_TYPE_SPS = 7
    private const val NAL_TYPE_PPS = 8

    // TsExtractor only recognizes a transport stream after five packets in a row.
    private const val MIN_INIT_PACKETS = 5

    // Packets in a row that must start with a sync byte before data counts as a transport stream.
    private const val SYNC_CHECK_PACKETS = 3

    private val START_CODE = byteArrayOf(0, 0, 0, 1)

    /**
     * What the start of a segment holds. [sps] and [pps] are the parameter sets seen before the
     * first video slice. [firstSliceIsIdr] distinguishes an independently decodable IDR from a
     * P/B slice that still depends on reference pictures from an earlier segment.
     */
    class SegmentHead(
        val patPacket: ByteArray,
        val pmtPacket: ByteArray,
        val videoPid: Int,
        val sps: ByteArray?,
        val pps: ByteArray?,
        val reachedFirstSlice: Boolean,
        val firstSliceIsIdr: Boolean
    ) {
        val hasParameterSets: Boolean get() = sps != null && pps != null
    }

    /**
     * Returns [playlist] with an init segment carrying the first segment's SPS and PPS, or null
     * when it does not need one. [fetchHead] loads the first [SEGMENT_HEAD_BYTES] of a segment.
     */
    fun withParameterSetInit(
        playlist: String,
        baseUri: String,
        fetchHead: (uri: String) -> SegmentHead?
    ): String? {
        val segmentUris = eligibleSegmentUris(playlist) ?: return null
        val second = fetchHead(UriUtil.resolve(baseUri, segmentUris[1])) ?: return null
        if (!second.reachedFirstSlice || !second.firstSliceIsIdr || second.hasParameterSets) return null
        val first = fetchHead(UriUtil.resolve(baseUri, segmentUris[0])) ?: return null
        if (!first.hasParameterSets || first.videoPid != second.videoPid) return null
        val init = buildInitSegment(first) ?: return null
        return insertInitSegment(playlist, "data:video/mp2t;base64," + init.toByteString().base64())
    }
    /**
     * Segment URIs of a playlist an init segment can be added to: a finished media playlist of at
     * least two clear segments with no init segment, byte ranges or discontinuities of its own.
     */
    fun eligibleSegmentUris(playlist: String): List<String>? {
        if (!playlist.trimStart().startsWith("#EXTM3U")) return null
        var ended = false
        val uris = ArrayList<String>()
        for (rawLine in playlist.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (!line.startsWith("#")) {
                uris += line
                continue
            }
            when {
                line == "#EXT-X-ENDLIST" -> ended = true
                line == "#EXT-X-DISCONTINUITY" -> return null
                line.startsWith("#EXT-X-STREAM-INF") ||
                    line.startsWith("#EXT-X-MAP") ||
                    line.startsWith("#EXT-X-BYTERANGE") ||
                    line.startsWith("#EXT-X-DEFINE") -> return null
                line.startsWith("#EXT-X-KEY") && !line.contains("METHOD=NONE") -> return null
            }
        }
        return uris.takeIf { ended && it.size >= 2 }
    }

    /** Puts an EXT-X-MAP for [initUri] in front of the first segment. */
    fun insertInitSegment(playlist: String, initUri: String): String? {
        val versionedPlaylist = ensureMapProtocolVersion(playlist) ?: return null
        val firstSegment = Regex("(?m)^#EXTINF").find(versionedPlaylist)?.range?.first ?: return null
        val newline = if (versionedPlaylist.contains("\r\n")) "\r\n" else "\n"
        return versionedPlaylist.substring(0, firstSegment) +
            "#EXT-X-MAP:URI=\"$initUri\"$newline" +
            versionedPlaylist.substring(firstSegment)
    }

    /**
     * EXT-X-MAP requires protocol version 6 or later. Raise a missing/older version without
     * lowering newer playlists; retain the original playlist's line ending style.
     */
    private fun ensureMapProtocolVersion(playlist: String): String? {
        val versionTag = Regex("(?m)^#EXT-X-VERSION:(\\d+)[ \\t]*$")
        val existing = versionTag.find(playlist)
        if (existing != null) {
            val version = existing.groupValues[1].toIntOrNull() ?: return null
            if (version >= 6) return playlist
            return versionTag.replaceFirst(playlist, "#EXT-X-VERSION:6")
        }

        val header = Regex("(?m)^#EXTM3U[ \\t]*$")
        val match = header.find(playlist) ?: return null
        val insertion = match.range.last + 1
        val newline = if (playlist.contains("\r\n")) "\r\n" else "\n"
        return playlist.substring(0, insertion) + newline +
            "#EXT-X-VERSION:6" + playlist.substring(insertion)
    }

    /** Reads the tables and the parameter sets ahead of the first video slice, or null if not H.264 TS. */
    fun scanSegmentHead(source: DataReader): SegmentHead? {
        val packets = PacketReader(source)
        if (!packets.findSync()) return null
        val data = packets.data
        var pmtPid = -1
        var videoPid = -1
        var patPacket: ByteArray? = null
        var pmtPacket: ByteArray? = null
        val video = ParameterSets()
        var inVideoPes = false

        while (true) {
            val packetStart = packets.nextPacket()
            if (packetStart < 0) break
            if (data.u8(packetStart) != TS_SYNC_BYTE) {
                // A broken sequence ends parsing. Preserve the probe's read bound and I/O failure
                // handling for this inconclusive prefix, without revisiting any previous packet.
                while (packets.nextPacket() >= 0) { /* discard */ }
                break
            }
            val unitStart = data.u8(packetStart + 1) and 0x40 != 0
            val pid = ((data.u8(packetStart + 1) and 0x1F) shl 8) or data.u8(packetStart + 2)
            val adaptation = (data.u8(packetStart + 3) shr 4) and 0x3
            var payload = packetStart + 4
            if (adaptation and 0x2 != 0) payload += 1 + data.u8(packetStart + 4)
            val packetEnd = packetStart + TS_PACKET_SIZE
            if (adaptation and 0x1 == 0 || payload >= packetEnd) continue

            when {
                pid == PAT_PID && unitStart && patPacket == null -> {
                    pmtPid = parsePmtPid(data, payload, packetEnd) ?: continue
                    patPacket = data.copyOfRange(packetStart, packetEnd)
                }
                pid == pmtPid && unitStart && pmtPacket == null -> {
                    videoPid = parseH264Pid(data, payload, packetEnd) ?: return null
                    pmtPacket = data.copyOfRange(packetStart, packetEnd)
                }
                pid == videoPid && videoPid >= 0 -> {
                    if (unitStart) {
                        val esStart = pesPayloadStart(data, payload, packetEnd)
                        inVideoPes = esStart != null
                        payload = esStart ?: continue
                    }
                    if (inVideoPes && video.consume(data, payload, packetEnd)) break
                }
            }
        }

        return SegmentHead(
            patPacket ?: return null,
            pmtPacket ?: return null,
            videoPid,
            video.sps,
            video.pps,
            reachedFirstSlice = video.firstSliceType != 0,
            firstSliceIsIdr = video.firstSliceType == 5,
        )
    }

    /** The init segment: the PAT and PMT, one video PES with the SPS and PPS, padded for sniffing. */
    fun buildInitSegment(head: SegmentHead): ByteArray? {
        val sps = head.sps ?: return null
        val pps = head.pps ?: return null
        // No PTS and an unbounded length: the reader takes the parameter sets without a frame.
        val pesHeader = byteArrayOf(0, 0, 1, 0xE0.toByte(), 0, 0, 0x80.toByte(), 0, 0)
        val pes = pesHeader + START_CODE + sps + START_CODE + pps
        val packets = ArrayList<ByteArray>()
        packets += head.patPacket
        packets += head.pmtPacket
        packets += packetize(head.videoPid, pes)
        while (packets.size < MIN_INIT_PACKETS) packets += nullPacket()
        val out = java.io.ByteArrayOutputStream(packets.size * TS_PACKET_SIZE)
        packets.forEach(out::write)
        return out.toByteArray()
    }

    /** Keep only the unread end of a read, with room for the next full request. */
    private class PacketReader(private val source: DataReader) {
        private val syncSpan = (SYNC_CHECK_PACKETS - 1) * TS_PACKET_SIZE
        val data = ByteArray(SEGMENT_HEAD_STEP_BYTES + syncSpan)
        private var position = 0
        private var limit = 0
        private var remaining = SEGMENT_HEAD_BYTES

        fun findSync(): Boolean {
            repeat(TS_PACKET_SIZE) {
                if (!ensure(syncSpan + 1)) return false
                if ((0 until SYNC_CHECK_PACKETS).all { data.u8(position + it * TS_PACKET_SIZE) == TS_SYNC_BYTE }) {
                    return true
                }
                position++
            }
            return false
        }

        fun nextPacket(): Int {
            if (!ensure(TS_PACKET_SIZE)) return -1
            val start = position
            position += TS_PACKET_SIZE
            return start
        }

        private fun ensure(count: Int): Boolean {
            while (limit - position < count) {
                if (remaining == 0) return false
                val request = minOf(SEGMENT_HEAD_STEP_BYTES, remaining)
                if (limit + request > data.size) {
                    data.copyInto(data, 0, position, limit)
                    limit -= position
                    position = 0
                }
                val read = source.read(data, limit, request)
                if (read == C.RESULT_END_OF_INPUT) return false
                if (read == 0) throw InterruptedIOException("HLS segment inspection made no read progress")
                limit += read
                remaining -= read
            }
            return true
        }
    }

    /** Annex B start codes and parameter sets may straddle any number of TS or PES boundaries. */
    private class ParameterSets {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var firstSliceType = 0

        private var zeros = 0
        private var expectHeader = false
        private var capturing = 0
        private var unit = ByteArray(128)
        private var size = 0

        /** Only retain the first SPS and PPS. Stop at the first coded slice, including non-IDR. */
        fun consume(data: ByteArray, start: Int, end: Int): Boolean {
            var i = start
            while (i < end) {
                if (capturing == 0 && !expectHeader && zeros == 0) {
                    // A byte above 1 cannot be part of 00 00 01. With no pending prefix,
                    // skip all three possible starts that would have to include that byte.
                    while (i + 2 < end && data.u8(i + 2) > 1) i += 3
                    if (i == end) break
                }
                val value = data.u8(i)
                if (value == 1 && zeros >= 2) {
                    // A unit is complete only at the next start code. All preceding zeros belong to it.
                    when (capturing) {
                        NAL_TYPE_SPS -> sps = unit.copyOf(size - zeros)
                        NAL_TYPE_PPS -> pps = unit.copyOf(size - zeros)
                    }
                    size = 0
                    capturing = 0
                    expectHeader = true
                } else {
                    if (expectHeader) {
                        expectHeader = false
                        val type = value and 0x1F
                        when (type) {
                            in 1..5 -> {
                                firstSliceType = type
                                return true
                            }
                            NAL_TYPE_SPS -> if (sps == null) capturing = type
                            NAL_TYPE_PPS -> if (pps == null) capturing = type
                        }
                    }
                    if (capturing != 0) {
                        if (size == unit.size) unit = unit.copyOf(size * 2)
                        unit[size++] = data[i]
                    }
                }
                zeros = if (value == 0) zeros + 1 else 0
                i++
            }
            return false
        }
    }

    /** Start of a section in a packet payload, past its pointer field. */
    private fun sectionStart(data: ByteArray, payload: Int, end: Int): Int? {
        val section = payload + 1 + data.u8(payload)
        return section.takeIf { it + 3 <= end }
    }

    private fun sectionEnd(data: ByteArray, section: Int, end: Int): Int? {
        val length = ((data.u8(section + 1) and 0x0F) shl 8) or data.u8(section + 2)
        // Ends before the CRC. A table spread over several packets is not handled.
        return (section + 3 + length - 4).takeIf { section + 3 + length <= end }
    }

    private fun parsePmtPid(data: ByteArray, payload: Int, end: Int): Int? {
        val section = sectionStart(data, payload, end) ?: return null
        if (data.u8(section) != 0x00) return null
        val programsEnd = sectionEnd(data, section, end) ?: return null
        var i = section + 8
        while (i + 4 <= programsEnd) {
            val programNumber = (data.u8(i) shl 8) or data.u8(i + 1)
            if (programNumber != 0) return ((data.u8(i + 2) and 0x1F) shl 8) or data.u8(i + 3)
            i += 4
        }
        return null
    }

    private fun parseH264Pid(data: ByteArray, payload: Int, end: Int): Int? {
        val section = sectionStart(data, payload, end) ?: return null
        if (data.u8(section) != 0x02 || section + 12 > end) return null
        val streamsEnd = sectionEnd(data, section, end) ?: return null
        val programInfoLength = ((data.u8(section + 10) and 0x0F) shl 8) or data.u8(section + 11)
        var i = section + 12 + programInfoLength
        while (i + 5 <= streamsEnd) {
            val streamType = data.u8(i)
            val pid = ((data.u8(i + 1) and 0x1F) shl 8) or data.u8(i + 2)
            if (streamType == STREAM_TYPE_H264) return pid
            i += 5 + (((data.u8(i + 3) and 0x0F) shl 8) or data.u8(i + 4))
        }
        return null
    }

    private fun pesPayloadStart(data: ByteArray, payload: Int, end: Int): Int? {
        if (payload + 9 > end) return null
        if (data.u8(payload) != 0 || data.u8(payload + 1) != 0 || data.u8(payload + 2) != 1) return null
        return (payload + 9 + data.u8(payload + 8)).takeIf { it <= end }
    }

    private fun packetize(pid: Int, payload: ByteArray): List<ByteArray> {
        val packets = ArrayList<ByteArray>()
        var offset = 0
        var continuity = 0
        while (offset < payload.size) {
            val chunk = minOf(TS_PAYLOAD_SIZE, payload.size - offset)
            val packet = ByteArray(TS_PACKET_SIZE)
            packet[0] = TS_SYNC_BYTE.toByte()
            packet[1] = ((if (offset == 0) 0x40 else 0) or ((pid shr 8) and 0x1F)).toByte()
            packet[2] = (pid and 0xFF).toByte()
            var write = 4
            if (chunk == TS_PAYLOAD_SIZE) {
                packet[3] = (0x10 or continuity).toByte()
            } else {
                // The adaptation field pads the last packet: its length byte, flags, then stuffing.
                val adaptationLength = TS_PAYLOAD_SIZE - 1 - chunk
                packet[3] = (0x30 or continuity).toByte()
                packet[4] = adaptationLength.toByte()
                if (adaptationLength > 0) {
                    packet[5] = 0
                    packet.fill(0xFF.toByte(), 6, 5 + adaptationLength)
                }
                write = 5 + adaptationLength
            }
            payload.copyInto(packet, write, offset, offset + chunk)
            packets += packet
            offset += chunk
            continuity = (continuity + 1) and 0x0F
        }
        return packets
    }

    private fun nullPacket(): ByteArray = ByteArray(TS_PACKET_SIZE) { 0xFF.toByte() }.also {
        it[0] = TS_SYNC_BYTE.toByte()
        it[1] = ((NULL_PID shr 8) and 0x1F).toByte()
        it[2] = (NULL_PID and 0xFF).toByte()
        it[3] = 0x10
    }

    private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF
}