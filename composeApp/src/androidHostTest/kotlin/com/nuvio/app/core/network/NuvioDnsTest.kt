package com.nuvio.app.core.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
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
        val malformed = dnsResponse(
            answerRecord(
                type = 1,
                ttlSeconds = 60L,
                data = byteArrayOf(203.toByte(), 0, 113, 7),
                // The answer owner begins immediately after the 29-byte question.
                owner = byteArrayOf(0xC0.toByte(), 29),
            ),
        )

        assertFailsWith<IOException> {
            DnsMessage.parseAnswer("example.com", malformed, 1)
        }
    }

    @Test
    fun rejectsDnsCompressionPointerThatPointsForward() {
        val malformed = dnsResponse(
            answerRecord(
                type = 1,
                ttlSeconds = 60L,
                data = byteArrayOf(203.toByte(), 0, 113, 7),
                owner = byteArrayOf(0xC0.toByte(), 30),
            ),
        )

        assertFailsWith<IOException> {
            DnsMessage.parseAnswer("example.com", malformed, 1)
        }
    }
    @Test
    fun acceptsDnsOverHttpsResponseAtProtocolMaximum() {
        val bytes = ByteArray(MAX_DOH_RESPONSE_BYTES) { 7 }

        assertEquals(
            MAX_DOH_RESPONSE_BYTES,
            readBoundedDohResponse(ByteArrayInputStream(bytes), bytes.size.toLong()).size,
        )
    }

    @Test
    fun acceptsUnknownLengthDnsOverHttpsResponseAtProtocolMaximum() {
        val bytes = ByteArray(MAX_DOH_RESPONSE_BYTES) { 7 }

        assertEquals(
            MAX_DOH_RESPONSE_BYTES,
            readBoundedDohResponse(ByteArrayInputStream(bytes), -1L).size,
        )
    }

    @Test
    fun rejectsDnsOverHttpsResponseOneByteOverProtocolMaximum() {
        val bytes = ByteArray(MAX_DOH_RESPONSE_BYTES + 1) { 7 }

        assertFailsWith<IOException> {
            readBoundedDohResponse(ByteArrayInputStream(bytes), -1L)
        }
    }

    @Test
    fun rejectsDeclaredOversizedDnsOverHttpsResponseBeforeReading() {
        val unreadable = object : InputStream() {
            override fun read(): Int = error("Oversized response must be rejected before reading")
        }

        assertFailsWith<IOException> {
            readBoundedDohResponse(unreadable, MAX_DOH_RESPONSE_BYTES.toLong() + 1L)
        }
    }

    @Test
    fun answerTtlIncludesShorterLivedCnameRecord() {
        val answer = DnsMessage.parseAnswer(
            hostname = "example.com",
            data = dnsResponse(
                answerRecord(
                    type = 5,
                    ttlSeconds = 30L,
                    data = dnsName("alias", "example", "com"),
                ),
                answerRecord(
                    type = 1,
                    ttlSeconds = 120L,
                    data = byteArrayOf(203.toByte(), 0, 113, 7),
                    owner = dnsName("alias", "example", "com"),
                ),
            ),
            type = 1,
        )

        assertEquals(
            InetAddress.getByAddress(byteArrayOf(203.toByte(), 0, 113, 7)),
            answer.addresses.single(),
        )
        assertEquals(30L, answer.ttlSeconds)
        assertTrue(answer.hasAnswerRecords)
    }

    @Test
    fun zeroTtlAddressRemainsAvailableButHasNoCacheLifetime() {
        val answer = DnsMessage.parseAnswer(
            hostname = "example.com",
            data = dnsResponse(
                answerRecord(
                    type = 1,
                    ttlSeconds = 0L,
                    data = byteArrayOf(203.toByte(), 0, 113, 7),
                ),
            ),
            type = 1,
        )

        assertEquals(1, answer.addresses.size)
        assertEquals(0L, answer.ttlSeconds)
        assertTrue(answer.hasAnswerRecords)
        assertNull(dnsCacheExpiryAtMs(answer.ttlSeconds, ageHeader = null, requestStartedAtMs = 1_000L))
    }

    @Test
    fun responseWithoutAnswerRecordsHasNoSyntheticTtl() {
        val answer = DnsMessage.parseAnswer(
            hostname = "example.com",
            data = dnsResponse(),
            type = 1,
        )

        assertTrue(answer.addresses.isEmpty())
        assertNull(answer.ttlSeconds)
        assertFalse(answer.hasAnswerRecords)
    }

    @Test
    fun absentAgeLeavesDnsTtlUnchanged() {
        assertEquals(120L, remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = null))
    }

    @Test
    fun ageIsSubtractedFromDnsTtlAndUsesFirstListMember() {
        assertEquals(40L, remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = "80"))
        assertEquals(40L, remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = "80, 100"))
    }

    @Test
    fun requestStartAnchorsExpirySoResponseTransitTimeCannotExtendDnsLifetime() {
        assertEquals(
            41_000L,
            dnsCacheExpiryAtMs(ttlSeconds = 120L, ageHeader = "80", requestStartedAtMs = 1_000L),
        )
    }

    @Test
    fun exhaustedZeroOrMalformedAgesAreNotCacheable() {
        assertNull(remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = "120"))
        assertNull(remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = "121"))
        assertNull(remainingDnsTtlSeconds(ttlSeconds = 0L, ageHeader = null))
        assertNull(remainingDnsTtlSeconds(ttlSeconds = null, ageHeader = null))
        assertNull(remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = "invalid"))
        assertNull(remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = "-1"))
        assertNull(remainingDnsTtlSeconds(ttlSeconds = 120L, ageHeader = ""))
    }

    @Test
    fun cacheExpiresEntryAtExactExpiryBoundary() {
        val cache = DnsAddressCache(maxEntries = 2)
        val address = address(1)

        assertTrue(cache.put("a", listOf(address), expiresAtMs = 10L, nowMs = 0L))
        assertEquals(listOf(address), cache.get("a", nowMs = 9L))
        assertNull(cache.get("a", nowMs = 10L))
        assertEquals(0, cache.size())
    }

    @Test
    fun cachePrunesExpiredEntriesBeforeInsertion() {
        val cache = DnsAddressCache(maxEntries = 2)
        val first = address(1)
        val second = address(2)
        val third = address(3)

        assertTrue(cache.put("expired", listOf(first), expiresAtMs = 5L, nowMs = 0L))
        assertTrue(cache.put("live", listOf(second), expiresAtMs = 100L, nowMs = 0L))
        assertTrue(cache.put("new", listOf(third), expiresAtMs = 100L, nowMs = 10L))

        assertEquals(2, cache.size())
        assertNull(cache.get("expired", nowMs = 10L))
        assertEquals(listOf(second), cache.get("live", nowMs = 10L))
        assertEquals(listOf(third), cache.get("new", nowMs = 10L))
    }

    @Test
    fun cacheEvictsLeastRecentlyUsedEntryAtCapacity() {
        val cache = DnsAddressCache(maxEntries = 2)
        val first = address(1)
        val second = address(2)
        val third = address(3)

        assertTrue(cache.put("first", listOf(first), expiresAtMs = 100L, nowMs = 0L))
        assertTrue(cache.put("second", listOf(second), expiresAtMs = 100L, nowMs = 0L))
        assertEquals(listOf(first), cache.get("first", nowMs = 1L))
        assertTrue(cache.put("third", listOf(third), expiresAtMs = 100L, nowMs = 2L))

        assertEquals(2, cache.size())
        assertEquals(listOf(first), cache.get("first", nowMs = 3L))
        assertNull(cache.get("second", nowMs = 3L))
        assertEquals(listOf(third), cache.get("third", nowMs = 3L))
    }

    @Test
    fun cacheClearInvalidatesInFlightInsertionFromPreviousGeneration() {
        val cache = DnsAddressCache(maxEntries = 2)
        val oldGeneration = cache.generation()
        val address = address(1)

        assertTrue(cache.put("before", listOf(address), expiresAtMs = 100L, nowMs = 0L, expectedGeneration = oldGeneration))
        cache.clear()

        assertFalse(
            cache.put(
                "late",
                listOf(address),
                expiresAtMs = 100L,
                nowMs = 1L,
                expectedGeneration = oldGeneration,
            ),
        )
        assertEquals(0, cache.size())
        assertNull(cache.get("late", nowMs = 1L))
        assertEquals(oldGeneration + 1L, cache.generation())
    }

    @Test
    fun startsIpv6LookupBeforeIpv4LookupRuns() {
        val ipv4 = DohAnswer(
            addresses = listOf(address(1)),
            ttlSeconds = 60L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 61_000L,
        )
        val ipv6Address = InetAddress.getByAddress(
            byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
        )
        val ipv6 = DohAnswer(
            addresses = listOf(ipv6Address),
            ttlSeconds = 30L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 31_000L,
        )
        var ipv6Started = false

        val result = resolveDohAnswers(
            queryIpv4 = {
                assertTrue(ipv6Started, "IPv6 must be enqueued before the blocking IPv4 request")
                ipv4
            },
            startIpv6 = { complete ->
                ipv6Started = true
                complete(Result.success(ipv6));
                {}
            },
        )

        assertEquals(listOf(address(1), ipv6Address), result.addresses)
        assertEquals(31_000L, result.cacheExpiresAtMs)
    }

    @Test
    fun ipv6LookupFailureDoesNotDiscardIpv4Answer() {
        val ipv4Address = address(4)
        val result = resolveDohAnswers(
            queryIpv4 = {
                DohAnswer(
                    addresses = listOf(ipv4Address),
                    ttlSeconds = 45L,
                    hasAnswerRecords = true,
                    cacheExpiresAtMs = 46_000L,
                )
            },
            startIpv6 = { complete ->
                complete(Result.failure(IOException("AAAA lookup failed")));
                {}
            },
        )

        assertEquals(listOf(ipv4Address), result.addresses)
        assertEquals(46_000L, result.cacheExpiresAtMs)
    }

    @Test
    fun returnsIpv4AfterResolutionDelayWhenIpv6IsStillPending() {
        val ipv4 = DohAnswer(
            addresses = listOf(address(4)),
            ttlSeconds = 120L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 121_000L,
        )
        val ipv6 = DohAnswer(
            addresses = listOf(ipv6Address()),
            ttlSeconds = 30L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 31_000L,
        )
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
        val ipv4 = DohAnswer(
            addresses = listOf(address(4)),
            ttlSeconds = 120L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 121_000L,
        )
        val ipv6 = DohAnswer(
            addresses = listOf(ipv6Address()),
            ttlSeconds = 30L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 31_000L,
        )
        val result = resolveDohAnswers(
            queryIpv4 = { ipv4 },
            startIpv6 = { complete ->
                complete(Result.success(ipv6));
                {}
            },
            resolutionDelayMs = 50L,
        )

        assertEquals(listOf(address(4), ipv6Address()), result.addresses)
        assertEquals(31_000L, result.cacheExpiresAtMs)
    }

    @Test
    fun lateIpv6FailureDoesNotInvokeCacheCallback() {
        val completeIpv6 = AtomicReference<((Result<DohAnswer>) -> Unit)?>(null)
        var lateCallbacks = 0
        val ipv4 = DohAnswer(
            addresses = listOf(address(4)),
            ttlSeconds = 120L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 121_000L,
        )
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
    fun lateIpv6CannotRepopulateCacheAfterProviderGenerationChanges() {
        val cache = DnsAddressCache(maxEntries = 2)
        val generation = cache.generation()
        val completeIpv6 = AtomicReference<((Result<DohAnswer>) -> Unit)?>(null)
        val ipv6 = DohAnswer(
            addresses = listOf(ipv6Address()),
            ttlSeconds = 30L,
            hasAnswerRecords = true,
            cacheExpiresAtMs = 31_000L,
        )

        resolveDohAnswers(
            queryIpv4 = { DohAnswer(listOf(address(4)), 120L, true, 121_000L) },
            startIpv6 = { complete -> completeIpv6.set(complete); {} },
            onLateIpv6 = { answer ->
                cache.put(
                    key = "provider|host",
                    addresses = answer.addresses,
                    expiresAtMs = requireNotNull(answer.cacheExpiresAtMs),
                    nowMs = 1L,
                    expectedGeneration = generation,
                )
            },
            resolutionDelayMs = 1L,
        )
        cache.clear()
        completeIpv6.get()!!.invoke(Result.success(ipv6))

        assertNull(cache.get("provider|host", 2L))
    }

    @Test
    fun cancelsIpv6LookupWhenIpv4LookupFails() {
        val ipv4Failure = IOException("A lookup failed")
        var ipv6Cancelled = false

        val actual = assertFailsWith<IOException> {
            resolveDohAnswers(
                queryIpv4 = { throw ipv4Failure },
                startIpv6 = { _ ->
                    {
                        ipv6Cancelled = true
                    }
                },
            )
        }

        assertSame(ipv4Failure, actual)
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
    val header = byteArrayOf(
        0,
        0,
        0x81.toByte(),
        0x80.toByte(),
        0,
        1,
        (answerRecords.size shr 8).toByte(),
        answerRecords.size.toByte(),
        0,
        0,
        0,
        0,
    )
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
        (type shr 8).toByte(),
        type.toByte(),
        0,
        1,
        (ttlSeconds ushr 24).toByte(),
        (ttlSeconds ushr 16).toByte(),
        (ttlSeconds ushr 8).toByte(),
        ttlSeconds.toByte(),
        (length shr 8).toByte(),
        length.toByte(),
    ) + data
}
