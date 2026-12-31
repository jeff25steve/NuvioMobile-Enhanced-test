package com.nuvio.app.features.trakt

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedItem
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TraktMutationDiagnosticsTest {
    private data class Record(val message: String, val throwable: Throwable?)

    private suspend fun captureLogs(block: suspend () -> Unit): List<Record> {
        val existingWriters = Logger.config.logWriterList.toList()
        val existingSeverity = Logger.config.minSeverity
        val lock = SynchronizedObject()
        val records = mutableListOf<Record>()
        val writer = object : LogWriter() {
            override fun isLoggable(tag: String, severity: Severity): Boolean =
                tag == "TraktScrobble" || tag == "TraktHistory"
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                synchronized(lock) { records += Record(message, throwable) }
            }
        }
        try {
            Logger.setLogWriters(writer)
            Logger.setMinSeverity(Severity.Debug)
            block()
            return synchronized(lock) { records.toList() }
        } finally {
            Logger.setLogWriters(existingWriters)
            Logger.setMinSeverity(existingSeverity)
        }
    }

    private fun assertNoPrivateFields(records: List<Record>, vararg markers: String) {
        assertTrue(records.isNotEmpty(), "Expected actionable diagnostic events")
        assertTrue(records.all { it.throwable == null }, "A raw Throwable was attached to diagnostic output")
        assertTrue(records.none { record -> markers.any { it in record.message } },
            "A private request, response, identity or error field was emitted")
    }

    @Test fun scrobbleRequestAndResponseKeepActionAndStatusWithoutPayloadOrCredentials() = runBlocking {
        val oldHttp = TraktScrobbleRepository.http
        val oldHeaders = TraktScrobbleRepository.authorizedHeaders
        var sent = 0
        try {
            TraktScrobbleRepository.authorizedHeaders = {
                mapOf("Authorization" to "Bearer short-secret", "trakt-api-key" to "api-secret")
            }
            TraktScrobbleRepository.http = TraktWriteHttp { method, url, headers, body ->
                sent++
                assertEquals("POST", method)
                assertTrue(url.endsWith("/scrobble/start"))
                assertEquals("Bearer short-secret", headers["Authorization"])
                assertTrue("fixture-private-title" in body && "tt7391842" in body)
                RawHttpResponse(
                    status = 200, statusText = "fixture-private-status",
                    url = "https://private.example/fixture-secret-path",
                    body = """{"action":"start","private":"fixture-response-secret"}""",
                    headers = mapOf("Set-Cookie" to "fixture-cookie-secret"),
                )
            }
            val records = captureLogs {
                TraktScrobbleRepository.scrobbleStart(
                    ProfileRepository.activeProfileId,
                    TraktScrobbleItem.Movie("fixture-private-title", 2026, TraktExternalIds(imdb = "tt7391842")),
                    13f,
                )
            }
            assertEquals(1, sent)
            assertNoPrivateFields(records, "short-", "secret", "tt7391842", "fixture-private-title",
                "fixture-private-status", "private.example", "Set-Cookie", "fixture-response")
            assertTrue(records.any { "scrobble start request" in it.message })
            assertTrue(records.any { "scrobble start response" in it.message && "200" in it.message })
        } finally {
            TraktScrobbleRepository.http = oldHttp
            TraktScrobbleRepository.authorizedHeaders = oldHeaders
        }
    }

    @Test fun scrobbleTransportFailureReportsTypeAndAttemptWithoutRawThrowable() = runBlocking {
        val oldHttp = TraktScrobbleRepository.http
        val oldHeaders = TraktScrobbleRepository.authorizedHeaders
        try {
            TraktScrobbleRepository.authorizedHeaders = { mapOf("Authorization" to "Bearer fixture-secret") }
            TraktScrobbleRepository.http = TraktWriteHttp { _, _, _, _ ->
                throw IllegalStateException("fixture-private-transport", IllegalArgumentException("fixture-private-cause"))
            }
            val records = captureLogs {
                TraktScrobbleRepository.scrobbleStart(
                    ProfileRepository.activeProfileId,
                    TraktScrobbleItem.Movie("fixture-failed-title", 2026, TraktExternalIds(imdb = "tt7391843")),
                    17f,
                )
            }
            assertNoPrivateFields(records, "fixture-secret", "tt7391843", "fixture-failed-title",
                "fixture-private-transport", "fixture-private-cause")
            assertTrue(records.any { "transport failure" in it.message && "1/1" in it.message && "IllegalStateException" in it.message })
        } finally {
            TraktScrobbleRepository.http = oldHttp
            TraktScrobbleRepository.authorizedHeaders = oldHeaders
        }
    }

    @Test fun historyDiagnosticsDoNotExposeUnknownEpisodeIdentityOrProviderError() = runBlocking {
        val oldHttp = TraktHistoryService.http
        val oldHeaders = TraktHistoryService.headers
        val oldEpisode = TraktHistoryService.traktEpisode
        val oldImdb = TraktHistoryService.imdbForTmdb
        try {
            resetTraktSyncRepository(authenticated = false)
            TraktHistoryService.traktEpisode = { TraktEpisodeResolution.Unavailable }
            TraktHistoryService.imdbForTmdb = { _, _ -> null }
            TraktHistoryService.headers = { mapOf("Authorization" to "Bearer fixture-history-secret") }
            TraktHistoryService.http = TraktWriteHttp { _, _, _, _ ->
                throw IllegalArgumentException("fixture-private-history-response")
            }
            val records = captureLogs {
                TraktHistoryService.addToHistory(listOf(WatchedItem(
                    id = "tt7391844", type = "series", name = "fixture-private-series",
                    season = 9, episode = 11, markedAtEpochMs = 0L,
                )))
                TraktHistoryService.addToHistory(listOf(WatchedItem(
                    id = "tt7391845", type = "movie", name = "fixture-private-film", markedAtEpochMs = 0L,
                )))
            }
            assertNoPrivateFields(records, "tt7391844", "tt7391845", "fixture-private-series",
                "fixture-private-film", "fixture-history-secret", "fixture-private-history-response", "S9E11")
            assertTrue(records.any { "episode" in it.message && ("unknown" in it.message || "unavailable" in it.message) })
            assertTrue(records.any { "history request failed" in it.message && "IllegalArgumentException" in it.message })
        } finally {
            TraktHistoryService.http = oldHttp
            TraktHistoryService.headers = oldHeaders
            TraktHistoryService.traktEpisode = oldEpisode
            TraktHistoryService.imdbForTmdb = oldImdb
            resetTraktSyncRepository(authenticated = false)
        }
    }

    @Test fun playbackDeletionFailureDoesNotExposeRemotePlaybackIdOrError() = runBlocking {
        val oldHttp = TraktHistoryService.http
        val oldHeaders = TraktHistoryService.headers
        try {
            val store = resetTraktSyncRepository(remote = FakeTraktSyncRemote().apply { fail = true })
            store.seed(syncedSnapshot().copy(playback = listOf(moviePlayback(987654321L, shawshank, 30f, "2026-12-01T00:00:00Z"))))
            reloadTraktSyncRepository()
            TraktHistoryService.headers = { mapOf("Authorization" to "Bearer fixture-delete-secret") }
            TraktHistoryService.http = TraktWriteHttp { method, url, _, _ ->
                assertEquals("DELETE", method)
                assertTrue(url.endsWith("/987654321"))
                throw IllegalStateException("fixture-private-delete-error")
            }
            val records = captureLogs { TraktHistoryService.removePlayback("tt0111161", null, null) }
            assertNoPrivateFields(records, "987654321", "tt0111161", "fixture-delete-secret", "fixture-private-delete-error")
            assertTrue(records.any { "playback" in it.message && "IllegalStateException" in it.message })
            assertTrue(TraktSyncRepository.state.value.snapshot.playback.any { it.id == 987654321L })
        } finally {
            TraktHistoryService.http = oldHttp
            TraktHistoryService.headers = oldHeaders
            resetTraktSyncRepository(authenticated = false)
        }
    }
}
