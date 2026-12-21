package com.avp.tv

import com.avp.tv.data.cache.DirectoryLruCache
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.network.readDirectory
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DirectoryReadTest {
    private val cache = DirectoryLruCache()
    private val parent = listOf(NetworkFileItem("1", "Movies", "Movies", "smb://nas/share/Movies", true))
    private val movies = listOf(NetworkFileItem("2", "Film.mp4", "Film.mp4", "smb://nas/share/Movies/Film.mp4", false))

    @Test fun sleepingDriveEventuallyListsMovies() = runTest {
        val attempts = mutableListOf<Boolean>()
        val items = cache.readDirectory("movies", smb = true) { retry ->
            attempts.add(retry)
            when (attempts.size) {
                1 -> throw SocketTimeoutException()
                2 -> emptyList()
                3 -> listOf(movies.first().copy(name = "poster.jpg", isVideo = false))
                else -> movies
            }
        }
        assertEquals(listOf(false, true, true, true), attempts)
        assertEquals(movies, items)
        assertEquals(movies, cache.get("movies")?.items)
    }

    @Test fun emptyParentAfterPlaybackKeepsCacheUntilRefreshRecovers() = runTest {
        cache.put("root", parent)
        val failure = runCatching {
            cache.readDirectory("root", smb = true) { emptyList() }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals(parent, cache.get("root")?.items)
        assertEquals(0L, cache.get("root")?.timestampMs)
        val updated = parent + movies
        cache.readDirectory("root", smb = true, manualRefresh = true) { updated }
        assertEquals(updated, cache.get("root")?.items)
        assertFalse(cache.get("root")!!.unconfirmedEmpty)
    }

    @Test fun genuinelyEmptyFolderIsNotCached() = runTest {
        var calls = 0
        assertTrue(cache.readDirectory("empty", smb = true) { calls++; emptyList() }.isEmpty())
        assertEquals(4, calls)
        assertNull(cache.get("empty"))
    }

    @Test fun repeatedManualRefreshCanConfirmExternalDeletion() = runTest {
        cache.put("root", parent)
        repeat(2) { index ->
            val result = runCatching {
                cache.readDirectory("root", smb = true, manualRefresh = true) { emptyList() }
            }
            if (index == 0) assertTrue(result.isFailure) else assertTrue(result.getOrThrow().isEmpty())
        }
        assertNull(cache.get("root"))
    }

    @Test fun navigationCancelsPendingRetries() = runTest {
        var calls = 0
        val job = launch {
            cache.readDirectory("old", smb = true) { calls++; emptyList() }
        }
        testScheduler.runCurrent()
        job.cancelAndJoin()
        assertEquals(1, calls)
        assertNull(cache.get("old"))
    }

    @Test fun timeoutDuringConfirmationDoesNotEraseParent() = runTest {
        cache.put("root", parent)
        runCatching { cache.readDirectory("root", smb = true) { emptyList() } }
        var calls = 0
        val result = runCatching {
            cache.readDirectory("root", smb = true, manualRefresh = true) {
                if (++calls == 2) throw SocketTimeoutException()
                emptyList()
            }
        }
        assertTrue(result.isFailure)
        assertEquals(parent, cache.get("root")?.items)
    }

    @Test fun lateEmptyReadCannotInvalidateANewerListing() = runTest {
        cache.put("root", parent)
        runCatching { cache.readDirectory("root", smb = true) { emptyList() } }
        cache.readDirectory("root", smb = true, manualRefresh = true) { retry ->
            if (!retry) cache.put("root", movies)
            emptyList()
        }
        assertEquals(movies, cache.get("root")?.items)
    }

    @Test fun authenticationFailureIsNotRetried() = runTest {
        var calls = 0
        val result = runCatching {
            cache.readDirectory("private", smb = true) { calls++; throw IOException("Authentication failed") }
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(1, calls)
    }

    @Test fun emptyFolderIsShownBeforeRetriesFinish() = runTest {
        val shown = mutableListOf<Pair<Long, List<NetworkFileItem>>>()
        val items = cache.readDirectory("empty", smb = true,
            onUnconfirmed = { shown.add(testScheduler.currentTime to it) }) { emptyList() }
        assertTrue(items.isEmpty())
        assertEquals(listOf(0L to emptyList<NetworkFileItem>()), shown)
        assertEquals(10_000L, testScheduler.currentTime)
    }

    @Test fun wakingDriveReplacesTheEmptyListing() = runTest {
        var calls = 0
        var shown = 0
        val items = cache.readDirectory("movies", smb = true, onUnconfirmed = { shown++ }) {
            if (++calls < 3) emptyList() else movies
        }
        assertEquals(1, shown)
        assertEquals(movies, items)
    }

    @Test fun suspiciousEmptyReplyIsNotShownOverCachedFiles() = runTest {
        cache.put("root", parent)
        var shown = 0
        runCatching { cache.readDirectory("root", smb = true, onUnconfirmed = { shown++ }) { emptyList() } }
        assertEquals(0, shown)
    }
}
