package com.nuvio.app.features.streams

import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StreamBadgeImportOwnershipTest {
    private val payload = """{"filters":[{"name":"Synthetic","pattern":"example"}]}"""
    private fun rules(vararg names: String): StreamBadgeRules = StreamBadgeRules(
        names.map { name ->
            StreamBadgeRulesParser.parse("https://$name.invalid", payload)
        },
    ).normalized()

    private class Fixture {
        val ownership = ProfileSettingsOwnership(1)
        var profile = 1
        val perProfile = mutableMapOf<Int, StreamBadgeRules>()
        var commits = 0
        var authRevision = 0

        init { select(1) }

        fun select(id: Int) {
            val selection = ownership.beginSelection(id) { profile = id }
            check(ownership.finishSelection(selection))
        }

        suspend fun import(url: String, fetch: suspend (String) -> String): StreamBadgeImportResult {
            val owner = checkNotNull(ownership.capture(profile))
            val capturedAuth = authRevision
            return importOwnedStreamBadgeRules(
                normalizedUrl = url,
                runIfCurrent = { action ->
                    if (authRevision != capturedAuth) false
                    else ownership.runIfCurrent(owner) { action(); true } ?: false
                },
                readRules = { perProfile[profile] ?: StreamBadgeRules() },
                fetch = fetch,
                commit = { result -> perProfile[profile] = result; commits++ },
            )
        }
    }

    @Test
    fun profileSwitchAndSameIndexAbaCannotWriteOldRules() = runTest {
        val fixture = Fixture()
        fixture.perProfile[1] = rules("first")
        fixture.perProfile[2] = rules("second")
        assertFailsWith<CancellationException> {
            fixture.import("https://new.invalid") {
                fixture.select(2)
                payload
            }
        }
        assertEquals(rules("first"), fixture.perProfile[1])
        assertEquals(rules("second"), fixture.perProfile[2])
        fixture.select(1)
        assertFailsWith<CancellationException> {
            fixture.import("https://new.invalid") {
                fixture.select(2)
                fixture.select(1)
                payload
            }
        }
        assertEquals(rules("first"), fixture.perProfile[1])
        assertEquals(0, fixture.commits)
    }

    @Test
    fun authRevocationAndLateErrorCannotPublish() = runTest {
        val fixture = Fixture()
        assertFailsWith<CancellationException> {
            fixture.import("https://new.invalid") {
                fixture.authRevision++
                payload
            }
        }
        assertFailsWith<CancellationException> {
            fixture.import("https://new.invalid") {
                fixture.select(2)
                error("synthetic transport error")
            }
        }
        assertEquals(0, fixture.commits)
    }

    @Test
    fun sameOwnerUsesLatestRulesAndDoesNotRestoreRemovedImports() = runTest {
        val fixture = Fixture()
        fixture.perProfile[1] = rules("removed")
        val result = fixture.import("https://new.invalid") {
            fixture.perProfile[1] = rules("other")
            payload
        }
        assertIs<StreamBadgeImportResult.Success>(result)
        assertEquals(listOf("https://other.invalid", "https://new.invalid"), result.rules.imports.map { it.sourceUrl })
        assertEquals(result.rules, fixture.perProfile[1])
        assertEquals("https://new.invalid", result.rules.activeImport?.sourceUrl)
        assertEquals(1, fixture.commits)
    }

    @Test
    fun capacityIsCheckedAgainAfterFetchAndExistingReplacementRemainsAllowed() = runTest {
        val fixture = Fixture()
        fixture.perProfile[1] = rules("one", "two")
        val rejected = fixture.import("https://new.invalid") {
            fixture.perProfile[1] = rules("one", "two", "three")
            payload
        }
        assertIs<StreamBadgeImportResult.Error>(rejected)
        assertEquals(rules("one", "two", "three"), fixture.perProfile[1])
        assertEquals(0, fixture.commits)
        var fetched = false
        assertIs<StreamBadgeImportResult.Error>(fixture.import("https://new.invalid") {
            fetched = true
            payload
        })
        assertTrue(!fetched)
        assertIs<StreamBadgeImportResult.Success>(fixture.import("https://two.invalid") { payload })
        assertEquals(3, fixture.perProfile[1]?.imports?.size)
        assertEquals("https://two.invalid", fixture.perProfile[1]?.activeImport?.sourceUrl)
        assertEquals(1, fixture.commits)
    }

    @Test
    fun cancelledCallerCannotCommitAndCurrentTransportErrorIsPreserved() = runTest {
        val fixture = Fixture()
        val cancelled = async {
            fixture.import("https://new.invalid") {
                currentCoroutineContext().cancel()
                payload
            }
        }
        assertFailsWith<CancellationException> { cancelled.await() }
        assertEquals(0, fixture.commits)
        val result = fixture.import("https://new.invalid") { error("synthetic failure") }
        assertEquals(StreamBadgeImportResult.Error("synthetic failure"), result)
        assertEquals(0, fixture.commits)
    }
}
