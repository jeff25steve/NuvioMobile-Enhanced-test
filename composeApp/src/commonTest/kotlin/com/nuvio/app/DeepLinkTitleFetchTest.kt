package com.nuvio.app

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DeepLinkTitleFetchTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun metadataLinkWaitsForVisibleMainAndReadyOwnerWithoutPolling() = runTest {
        val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
        var visible = false
        var owner: Int? = null
        var opens = 0
        var consumes = 0
        val work = launch {
            consumeMetaDeepLinkWhenReady(
                readinessChanges = changes.map { Unit },
                captureOwner = { owner.takeIf { visible } },
                isCurrent = { visible && it == owner },
                isPending = { true },
                open = { opens++ },
                consumeIfCurrent = { captured ->
                    if (visible && captured == owner) {
                        consumes++
                        true
                    } else false
                },
            )
        }
        runCurrent()
        assertEquals(0, opens)
        owner = 1
        changes.value++
        runCurrent()
        assertEquals(0, opens)
        visible = true
        changes.value++
        work.join()
        assertEquals(1, opens)
        assertEquals(1, consumes)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun ownerRevokedDuringNavigationDoesNotConsumeOldOwnerOrDuplicateRoute() = runTest {
        val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
        var owner: Int? = 1
        var currentRoute: String? = null
        var routePushes = 0
        val consumedOwners = mutableListOf<Int>()
        val work = launch {
            consumeMetaDeepLinkWhenReady(
                readinessChanges = changes.map { Unit },
                captureOwner = { owner },
                isCurrent = { it == owner },
                isPending = { true },
                open = {
                    // Same type/id navigation guard used by NuvioNavigator.
                    if (currentRoute != "movie:tt1") {
                        currentRoute = "movie:tt1"
                        routePushes++
                        owner = null
                        changes.value++
                    }
                },
                consumeIfCurrent = { captured ->
                    if (captured == owner) {
                        consumedOwners += captured
                        true
                    } else false
                },
            )
        }
        runCurrent()
        assertEquals(1, routePushes)
        assertEquals(emptyList(), consumedOwners)
        owner = 2
        changes.value++
        work.join()
        assertEquals(1, routePushes)
        assertEquals(listOf(2), consumedOwners)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun newerPendingLinkCancelsOwnerWaitWithoutOpeningObsoleteRoute() = runTest {
        val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
        var opens = 0
        val work = launch {
            consumeMetaDeepLinkWhenReady<Int>(
                readinessChanges = changes.map { Unit },
                captureOwner = { null },
                isCurrent = { true },
                isPending = { true },
                open = { opens++ },
                consumeIfCurrent = { true },
            )
        }
        runCurrent()
        work.cancelAndJoin()
        changes.value++
        runCurrent()
        assertEquals(0, opens)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun replacementBeforeReadyOwnerPreventsStaleNavigation() = runTest {
        val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
        var pending = true
        var owner: Int? = null
        var opens = 0
        val work = launch {
            consumeMetaDeepLinkWhenReady(
                readinessChanges = changes.map { Unit },
                captureOwner = { owner },
                isCurrent = { it == owner },
                isPending = { pending },
                open = { opens++ },
                consumeIfCurrent = { true },
            )
        }
        runCurrent()
        pending = false
        owner = 1
        changes.value++
        work.join()
        assertEquals(0, opens)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun androidDeepLinkNavigatesImmediatelyWithoutWaitingForTitleAndStartsDetails() = runTest {
        val calls = mutableListOf<String>()
        val start = testScheduler.currentTime
        val title = openMetaDeepLink(
            requiresNativeRouteTitle = false,
            fallbackTitle = "Details",
            fetchTitle = {
                calls += "title-fetch"
                delay(1_000L)
                "Network title"
            },
            navigate = { calls += "navigate:$it"; true },
            startStandaloneDetailsLoad = { calls += "details-load" },
        )
        assertEquals("Details", title)
        assertEquals(start, testScheduler.currentTime)
        assertEquals(listOf("navigate:Details", "details-load"), calls)
    }

    @Test
    fun androidDeepLinkUsesExistingNavigationPrefetchWhenAvailable() = runTest {
        val calls = mutableListOf<String>()
        openMetaDeepLink(
            requiresNativeRouteTitle = false,
            fallbackTitle = "Details",
            fetchTitle = {
                calls += "title-fetch"
                "Network title"
            },
            navigate = {
                calls += "navigate:$it"
                calls += "existing-prefetch"
                true
            },
        )
        assertEquals(listOf("navigate:Details", "existing-prefetch"), calls)
    }

    @Test
    fun androidDuplicateRouteDoesNotStartAnotherDetailsLoad() = runTest {
        val calls = mutableListOf<String>()
        openMetaDeepLink(
            requiresNativeRouteTitle = false,
            fallbackTitle = "Details",
            fetchTitle = {
                calls += "title-fetch"
                "Network title"
            },
            navigate = {
                calls += "duplicate:$it"
                false
            },
            startStandaloneDetailsLoad = { calls += "details-load" },
        )
        assertEquals(listOf("duplicate:Details"), calls)
    }

    @Test
    fun nativeDeepLinkRetainsMetadataTitleBeforeNavigation() = runTest {
        val calls = mutableListOf<String>()
        val title = openMetaDeepLink(
            requiresNativeRouteTitle = true,
            fallbackTitle = "Details",
            fetchTitle = {
                calls += "title-fetch"
                delay(30L)
                "Dune"
            },
            navigate = { calls += "navigate:$it"; true },
            startStandaloneDetailsLoad = { calls += "android-details-load" },
        )
        assertEquals("Dune", title)
        assertEquals(listOf("title-fetch", "navigate:Dune"), calls)
    }

    @Test
    fun returnsTitleWhenMetadataFetchCompletesBeforeTimeout() = runTest {
        assertEquals("Dune", fetchDeepLinkTitleOrNull(timeoutMs = 100L) { "Dune" })
    }

    @Test
    fun returnsNullWhenMetadataFetchExceedsTimeout() = runTest {
        assertNull(
            fetchDeepLinkTitleOrNull(timeoutMs = 10L) {
                delay(100L)
                "Too late"
            },
        )
    }

    @Test
    fun propagatesParentCancellationInsteadOfTreatingItAsMissingMetadata() = runTest {
        assertFailsWith<TimeoutCancellationException> {
            withTimeout(10L) {
                fetchDeepLinkTitleOrNull(timeoutMs = 1_000L) {
                    awaitCancellation()
                }
            }
        }
    }

    @Test
    fun propagatesFatalErrorsInsteadOfTreatingThemAsMissingMetadata() = runTest {
        val fatal = AssertionError("fatal metadata failure")
        assertFailsWith<AssertionError> {
            fetchDeepLinkTitleOrNull(timeoutMs = 100L) {
                throw fatal
            }
        }
    }

    @Test
    fun returnsNullWhenMetadataFetchFails() = runTest {
        assertNull(
            fetchDeepLinkTitleOrNull(timeoutMs = 100L) {
                error("metadata unavailable")
            },
        )
    }
}
