package com.nuvio.app.core.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NuvioDnsTest {
    @Test
    fun rejectsDnsCompressionPointerThatPointsToItsOwnLocation() {
        val malformed = dnsResponse(answerRecord(1, 60L, byteArrayOf(203.toByte(), 0, 113, 7), owner = byteArrayOf(0xC0.toByte(), 29)))
        assertFailsWith<IOException> { DnsMessage.parseAnswer("example.com", malformed, 1) }
    }

    @Test
    fun rejectsDnsCompressionPointerThatPointsForward() {
        val malformed = dnsResponse(answerRecord(1, 60L, byteArrayOf(203.toByte(), 0, 113, 7), owner = byteArrayOf(0xC0.toByte(), 30)))
        assertFailsWith<IOException> { DnsMessage.parseAnswer("example.com", malformed, 1) }
    }

    @Test
    fun acceptsDnsOverHttpsResponseAtProtocolMaximum() {
        val bytes = ByteArray(MAX_DOH_RESPONSE_BYTES) { 7 }
        assertEquals(MAX_DOH_RESPONSE_BYTES, readBoundedDohResponse(ByteArrayInputStream(bytes), bytes.size.toLong()).size)
    }

    @Test
    fun acceptsUnknownLengthDnsOverHttpsResponseAtProtocolMaximum() {
        val bytes = ByteArray(MAX_DOH_RESPONSE_BYTES) { 7 }
        assertEquals(MAX_DOH_RESPONSE_BYTES, readBoundedDohResponse(ByteArrayInputStream(bytes), -1L).size)
    }

    @Test
    fun rejectsDnsOverHttpsResponseOneByteOverProtocolMaximum() {
        val bytes = ByteArray(MAX_DOH_RESPONSE_BYTES + 1) { 7 }
        assertFailsWith<IOException> { readBoundedDohResponse(ByteArrayInputStream(bytes), -1L) }
    }

    @Test
    fun rejectsDeclaredOversizedDnsOverHttpsResponseBeforeReading() {
        val unreadable = object : InputStream() {
            override fun read(): Int = error("Oversized response must be rejected before reading")
        }
        assertFailsWith<IOException> { readBoundedDohResponse(unreadable, MAX_DOH_RESPONSE_BYTES.toLong() + 1L) }
    }

    @Test
    fun answerTtlIncludesShorterLivedCnameRecord() {
        val answer = DnsMessage.parseAnswer(
            "example.com",
            dnsResponse(
                answerRecord(5, 30L, dnsName("alias", "example", "com")),
                answerRecord(1, 120L, byteArrayOf(203.toByte(), 0, 113, 7), owner = dnsName("alias", "example", "com")),
            ),
            1,
        )
        assertEquals(InetAddress.getByAddress(byteArrayOf(203.toByte(), 0, 113, 7)), answer.addresses.single())
        assertEquals(30L, answer.ttlSeconds)
        assertTrue(answer.hasAnswerRecords)
    }

    @Test
    fun zeroTtlAddressRemainsAvailableButHasNoCacheLifetime() {
        val answer = DnsMessage.parseAnswer("example.com", dnsResponse(answerRecord(1, 0L, byteArrayOf(203.toByte(), 0, 113, 7))), 1)
        assertEquals(1, answer.addresses.size)
        assertEquals(0L, answer.ttlSeconds)
        assertTrue(answer.hasAnswerRecords)
        assertNull(dnsCacheExpiryAtMs(answer.ttlSeconds, ageHeader = null, requestStartedAtMs = 1_000L))
    }

    @Test
    fun responseWithoutAnswerRecordsHasNoSyntheticTtl() {
        val answer = DnsMessage.parseAnswer("example.com", dnsResponse(), 1)
        assertTrue(answer.addresses.isEmpty())
        assertNull(answer.ttlSeconds)
        assertFalse(answer.hasAnswerRecords)
    }

    @Test
    fun absentAgeLeavesDnsTtlUnchanged() { assertEquals(120L, remainingDnsTtlSeconds(120L, null)) }

    @Test
    fun ageIsSubtractedFromDnsTtlAndUsesFirstListMember() {
        assertEquals(40L, remainingDnsTtlSeconds(120L, "80"))
        assertEquals(40L, remainingDnsTtlSeconds(120L, "80, 100"))
    }

    @Test
    fun requestStartAnchorsExpirySoResponseTransitTimeCannotExtendDnsLifetime() {
        assertEquals(41_000L, dnsCacheExpiryAtMs(120L, "80", 1_000L))
    }

    @Test
    fun exhaustedZeroOrMalformedAgesAreNotCacheable() {
        assertNull(remainingDnsTtlSeconds(120L, "120"))
        assertNull(remainingDnsTtlSeconds(120L, "121"))
        assertNull(remainingDnsTtlSeconds(0L, null))
        assertNull(remainingDnsTtlSeconds(null, null))
        assertNull(remainingDnsTtlSeconds(120L, "invalid"))
        assertNull(remainingDnsTtlSeconds(120L, "-1"))
        assertNull(remainingDnsTtlSeconds(120L, ""))
    }

    @Test
    fun cacheExpiresEntryAtExactExpiryBoundary() {
        val cache = DnsAddressCache(2)
        val address = address(1)
        assertTrue(cache.put("a", listOf(address), 10L, 0L))
        assertEquals(listOf(address), cache.get("a", 9L))
        assertNull(cache.get("a", 10L))
        assertEquals(0, cache.size())
    }

    @Test
    fun cachePrunesExpiredEntriesBeforeInsertion() {
        val cache = DnsAddressCache(2)
        val first = address(1)
        val second = address(2)
        val third = address(3)
        assertTrue(cache.put("expired", listOf(first), 5L, 0L))
        assertTrue(cache.put("live", listOf(second), 100L, 0L))
        assertTrue(cache.put("new", listOf(third), 100L, 10L))
        assertEquals(2, cache.size())
        assertNull(cache.get("expired", 10L))
        assertEquals(listOf(second), cache.get("live", 10L))
        assertEquals(listOf(third), cache.get("new", 10L))
    }

    @Test
    fun cacheEvictsLeastRecentlyUsedEntryAtCapacity() {
        val cache = DnsAddressCache(2)
        val first = address(1)
        val second = address(2)
        val third = address(3)
        assertTrue(cache.put("first", listOf(first), 100L, 0L))
        assertTrue(cache.put("second", listOf(second), 100L, 0L))
        assertEquals(listOf(first), cache.get("first", 1L))
        assertTrue(cache.put("third", listOf(third), 100L, 2L))
        assertEquals(2, cache.size())
        assertEquals(listOf(first), cache.get("first", 3L))
        assertNull(cache.get("second", 3L))
        assertEquals(listOf(third), cache.get("third", 3L))
    }

    @Test
    fun cacheClearInvalidatesInFlightInsertionFromPreviousGeneration() {
        val cache = DnsAddressCache(2)
        val generation = cache.generation()
        val address = address(1)
        assertTrue(cache.put("before", listOf(address), 100L, 0L, generation))
        cache.clear()
        assertFalse(cache.put("late", listOf(address), 100L, 1L, generation))
        assertEquals(0, cache.size())
        assertNull(cache.get("late", 1L))
        assertEquals(generation + 1L, cache.generation())
    }

    @Test
    fun startsIpv6LookupBeforeIpv4LookupRuns() {
        val ipv4 = DohAnswer(listOf(address(1)), 60L, true, 61_000L)
        val ipv6 = DohAnswer(listOf(ipv6Address()), 30L, true, 31_000L)
        var ipv6Started = false
        val result = resolveDohAnswers(
            queryIpv4 = { assertTrue(ipv6Started); ipv4 },
            startIpv6 = { complete -> ipv6Started = true; complete(Result.success(ipv6)); {} },
        )
        assertEquals(listOf(address(1), ipv6Address()), result.addresses)
        assertEquals(31_000L, result.cacheExpiresAtMs)
    }

    @Test
    fun ipv6LookupFailureDoesNotDiscardIpv4Answer() {
        val result = resolveDohAnswers(
            queryIpv4 = { DohAnswer(listOf(address(4)), 45L, true, 46_000L) },
            startIpv6 = { complete -> complete(Result.failure(IOException("AAAA lookup failed"))); {} },
        )
        assertEquals(listOf(address(4)), result.addresses)
        assertEquals(46_000L, result.cacheExpiresAtMs)
    }

    @Test
    fun returnsIpv4AfterResolutionDelayWhenIpv6IsStillPending() {
        val ipv4 = DohAnswer(listOf(address(4)), 120L, true, 121_000L)
        val ipv6 = DohAnswer(listOf(ipv6Address()), 30L, true, 31_000L)
        val completeIpv6 = AtomicReference<((Result<DohAnswer>) -> Unit)?>(null)
        var lateAnswer: DohAnswer? = null
        val startedAt = System.nanoTime()
        val result = resolveDohAnswers(
            queryIpv4 = { ipv4 },
            startIpv6 = { complete -> completeIpv6.set(complete); {} },
            onLateIpv6 = { lateAnswer = it },
            resolutionDelayMs = 20L,
        )
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertEquals(listOf(address(4)), result.addresses)
        assertEquals(121_000L, result.cacheExpiresAtMs)
        assertTrue(elapsedMs < 250L, "Slow AAAA must not hold up the IPv4 result")
        completeIpv6.get()!!.invoke(Result.success(ipv6))
        assertSame(ipv6, lateAnswer)
    }

    @Test
    fun includesIpv6ThatCompletesWithinResolutionDelay() {
        val ipv4 = DohAnswer(listOf(address(4)), 120L, true, 121_000L)
        val ipv6 = DohAnswer(listOf(ipv6Address()), 30L, true, 31_000L)
        val result = resolveDohAnswers(
            queryIpv4 = { ipv4 },
            startIpv6 = { complete -> complete(Result.success(ipv6)); {} },
            resolutionDelayMs = 50L,
        )
        assertEquals(listOf(address(4), ipv6Address()), result.addresses)
        assertEquals(31_000L, result.cacheExpiresAtMs)
    }

    @Test
    fun lateIpv6FailureDoesNotInvokeCacheCallback() {
        val completeIpv6 = AtomicReference<((Result<DohAnswer>) -> Unit)?>(null)
        var lateCallbacks = 0
        val ipv4 = DohAnswer(listOf(address(4)), 120L, true, 121_000L)
        val result = resolveDohAnswers(
            queryIpv4 = { ipv4 },
            startIpv6 = { complete -> completeIpv6.set(complete); {} },
            onLateIpv6 = { lateCallbacks++ },
            resolutionDelayMs = 1L,
        )
        completeIpv6.get()!!.invoke(Result.failure(IOException("late AAAA failure")))
        assertEquals(listOf(address(4)), result.addresses)
        assertEquals(0, lateCallbacks)
    }

    @Test
    fun cacheAcceptsLateIpv6OnlyForTheProviderGenerationThatStartedIt() {
        val cache = DnsAddressCache(2)
        val firstGeneration = cache.generation()
        val ipv6 = ipv6Address()
        assertTrue(cache.put("provider|host", listOf(ipv6), 100L, 1L, firstGeneration))
        cache.clear()
        assertFalse(cache.put("provider|host", listOf(ipv6), 100L, 2L, firstGeneration))
        assertNull(cache.get("provider|host", 2L))
    }

    @Test
    fun cancelsIpv6LookupWhenIpv4LookupFails() {
        val failure = IOException("A lookup failed")
        var ipv6Cancelled = false
        val actual = assertFailsWith<IOException> {
            resolveDohAnswers(
                queryIpv4 = { throw failure },
                startIpv6 = { _ -> { ipv6Cancelled = true } },
            )
        }
        assertSame(failure, actual)
        assertTrue(ipv6Cancelled)
    }

    private fun address(lastOctet: Int): InetAddress =
        InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, lastOctet.toByte()))

    private fun ipv6Address(): InetAddress = InetAddress.getByAddress(
        byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
    )
}

private fun dnsResponse(vararg answerRecords: ByteArray): ByteArray {
    val query = DnsMessage.query("example.com", 1)
    val header = byteArrayOf(0, 0, 0x81.toByte(), 0x80.toByte(), 0, 1,
        (answerRecords.size shr 8).toByte(), answerRecords.size.toByte(), 0, 0, 0, 0)
    val question = query.copyOfRange(12, query.size)
    val answers = answerRecords.fold(ByteArray(0)) { combined, record -> combined + record }
    return header + question + answers
}

private fun dnsName(vararg labels: String): ByteArray =
    labels.fold(ByteArray(0)) { result, label ->
        val bytes = label.encodeToByteArray()
        result + byteArrayOf(bytes.size.toByte()) + bytes
    } + byteArrayOf(0)

private fun answerRecord(
    type: Int,
    ttlSeconds: Long,
    data: ByteArray,
    owner: ByteArray = byteArrayOf(0xC0.toByte(), 0x0C),
): ByteArray {
    val length = data.size
    return owner + byteArrayOf(
        (type shr 8).toByte(), type.toByte(), 0, 1,
        (ttlSeconds ushr 24).toByte(), (ttlSeconds ushr 16).toByte(),
        (ttlSeconds ushr 8).toByte(), ttlSeconds.toByte(),
        (length shr 8).toByte(), length.toByte(),
    ) + data
}
