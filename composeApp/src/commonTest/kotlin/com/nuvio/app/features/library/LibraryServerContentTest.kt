package com.nuvio.app.features.library

import com.nuvio.app.features.servers.FakeServerProvider
import com.nuvio.app.features.servers.ServerFailure
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.servers.installFakeServer
import com.nuvio.app.features.servers.removeFakeServer
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryServerContentTest {
    @AfterTest
    fun tearDown() = removeFakeServer()

    @Test
    fun loadsAShelfForEverySelectedLibrary() = runTest {
        installFakeServer(FakeServerProvider(movieCount = 5))

        val shelves = loadServerShelves()

        assertEquals(listOf("Box · Movies", "Box · Shows"), shelves.map { it.ref.title })
        assertTrue(shelves.all { it.failure == null && it.section?.items?.size == 5 && it.section?.hasMore == false })
    }

    @Test
    fun keepsSuccessfulEmptyLibrariesAsVisibleShelves() = runTest {
        installFakeServer(FakeServerProvider(movieCount = 0))

        val shelves = loadServerShelves()

        assertEquals(listOf("Box · Movies", "Box · Shows"), shelves.map { it.ref.title })
        assertTrue(
            shelves.all { shelf ->
                shelf.failure == null &&
                    shelf.section != null &&
                    shelf.section.items.isEmpty()
            },
        )
    }

    @Test
    fun reportsAFailingLibraryWithoutHidingTheOthers() = runTest {
        installFakeServer(FakeServerProvider(movieCount = 5).apply { failingLibraries += "20" })

        val (movies, shows) = loadServerShelves()

        assertEquals(5, movies.section?.items?.size)
        assertNull(shows.section)
        assertEquals(ServerFailure.UNREACHABLE, shows.failure)
    }

    @Test
    fun retryingOneFailedLibraryOnlyFetchesThatShelfAndPreservesHealthyShelf() = runTest {
        val provider = FakeServerProvider(movieCount = 5).apply {
            failingLibraries += FakeServerProvider.SERIES_LIBRARY.id
        }
        installFakeServer(provider)

        val initial = loadServerShelves()
        val healthy = initial.single { it.ref.library.id == FakeServerProvider.MOVIE_LIBRARY.id }
        val failed = initial.single { it.ref.library.id == FakeServerProvider.SERIES_LIBRARY.id }
        assertEquals(ServerFailure.UNREACHABLE, failed.failure)

        provider.libraryRequests.clear()
        provider.failingLibraries.remove(FakeServerProvider.SERIES_LIBRARY.id)

        val loading = markServerShelfLoading(initial, failed.ref)

        assertTrue(loading.single { it.ref.library.id == FakeServerProvider.SERIES_LIBRARY.id }.isLoading)
        assertEquals(healthy, loading.single { it.ref.library.id == FakeServerProvider.MOVIE_LIBRARY.id })

        val refreshed = loadServerShelf(failed.ref)

        assertEquals(listOf(FakeServerProvider.SERIES_LIBRARY.id), provider.libraryRequests)
        assertNull(refreshed.failure)
        assertEquals(5, refreshed.section?.items?.size)

        val merged = replaceServerShelf(loading, refreshed)

        assertEquals(healthy, merged.single { it.ref.library.id == FakeServerProvider.MOVIE_LIBRARY.id })
        assertEquals(5, merged.single { it.ref.library.id == FakeServerProvider.SERIES_LIBRARY.id }.section?.items?.size)
        assertEquals(initial.map { it.ref.connection.id to it.ref.library.id }, merged.map { it.ref.connection.id to it.ref.library.id })
    }

    @Test
    fun retryingOneShelfAndReplacingItDoesNotChangeTheOtherFailures() = runTest {
        val provider = FakeServerProvider(movieCount = 5).apply {
            failingLibraries += FakeServerProvider.SERIES_LIBRARY.id
        }
        installFakeServer(provider)

        val initial = loadServerShelves()
        val failed = initial.single { it.ref.library.id == FakeServerProvider.SERIES_LIBRARY.id }
        val missing = failed.ref.copy(library = failed.ref.library.copy(id = "missing"))
        val unchanged = markServerShelfLoading(initial, missing)

        assertEquals(initial, unchanged)

        val refreshed = loadServerShelf(failed.ref)
        val merged = replaceServerShelf(initial, refreshed)

        assertEquals(ServerFailure.UNREACHABLE, merged.single { it.ref.library.id == FakeServerProvider.SERIES_LIBRARY.id }.failure)
        assertEquals(initial.first(), merged.first())
    }

    @Test
    fun skipsDisabledServers() = runTest {
        val connection = installFakeServer()
        ServerRepository.setEnabled(connection.id, false)

        assertTrue(loadServerShelves().isEmpty())
    }
}
