package com.avp.tv.data.sync

import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the avp_sync.json merge rules in [MultiTvSyncManager.mergePayloads] and the
 * JSON round trip in [MultiTvSyncManager.serializePayload] / [MultiTvSyncManager.parsePayload].
 */
class MultiTvSyncMergeTest {

    private val now = System.currentTimeMillis()
    private val day = 24L * 60L * 60L * 1000L

    private fun watch(
        uri: String,
        lastPlayedMs: Long,
        positionMs: Long = 0L,
        completed: Boolean = false,
        title: String = uri
    ) = WatchHistoryEntity(
        uri = uri,
        title = title,
        serverId = 1L,
        parentPath = "Movies",
        positionMs = positionMs,
        durationMs = 100_000L,
        lastPlayedMs = lastPlayedMs,
        completed = completed
    )

    private fun fav(fullUri: String, addedAtMs: Long, sortOrder: Int = 0, alias: String = fullUri) = FavoriteEntity(
        alias = alias,
        serverId = 1L,
        path = fullUri.substringAfterLast('/'),
        fullUri = fullUri,
        protocol = "SMB",
        isDirectory = true,
        sortOrder = sortOrder,
        addedAtMs = addedAtMs
    )

    private fun merge(local: SyncPayload, remote: SyncPayload) = MultiTvSyncManager.mergePayloads(local, remote)

    // ---- Watch history ----

    @Test
    fun watchHistoryKeepsNewestEntryPerUri() {
        val local = SyncPayload(watchHistory = listOf(watch("a", lastPlayedMs = now - 1_000, positionMs = 10)))
        val remote = SyncPayload(watchHistory = listOf(watch("a", lastPlayedMs = now, positionMs = 50)))

        val merged = merge(local, remote)
        assertEquals(1, merged.watchHistory.size)
        assertEquals(50L, merged.watchHistory[0].positionMs)

        // Same in the other direction: newer local wins
        val merged2 = merge(remote.copy(), local.copy(watchHistory = listOf(watch("a", lastPlayedMs = now - 5_000))))
        assertEquals(50L, merged2.watchHistory[0].positionMs)
    }

    @Test
    fun watchHistoryTieBreaksOnCompletedOrFurtherPosition() {
        val remoteEntry = watch("a", lastPlayedMs = now, positionMs = 40)

        val furtherLocal = merge(
            SyncPayload(watchHistory = listOf(watch("a", lastPlayedMs = now, positionMs = 60))),
            SyncPayload(watchHistory = listOf(remoteEntry))
        )
        assertEquals(60L, furtherLocal.watchHistory[0].positionMs)

        val completedLocal = merge(
            SyncPayload(watchHistory = listOf(watch("a", lastPlayedMs = now, positionMs = 10, completed = true))),
            SyncPayload(watchHistory = listOf(remoteEntry))
        )
        assertTrue(completedLocal.watchHistory[0].completed)

        val behindLocal = merge(
            SyncPayload(watchHistory = listOf(watch("a", lastPlayedMs = now, positionMs = 5))),
            SyncPayload(watchHistory = listOf(remoteEntry))
        )
        assertEquals(40L, behindLocal.watchHistory[0].positionMs)
    }

    @Test
    fun watchHistoryUnionIsSortedNewestFirstAndCappedAt200() {
        val local = SyncPayload(watchHistory = (0 until 150).map { watch("local$it", lastPlayedMs = now - it * 2L) })
        val remote = SyncPayload(watchHistory = (0 until 150).map { watch("remote$it", lastPlayedMs = now - it * 2L - 1) })

        val merged = merge(local, remote)
        assertEquals(200, merged.watchHistory.size)
        assertEquals("local0", merged.watchHistory.first().uri)
        val timestamps = merged.watchHistory.map { it.lastPlayedMs }
        assertEquals(timestamps.sortedDescending(), timestamps)
    }

    // ---- Favorites & tombstones ----

    @Test
    fun favoritesAreUnionedByFullUri() {
        val local = SyncPayload(favorites = listOf(fav("smb://nas/a", now - 10), fav("smb://nas/shared", now - 50, alias = "old")))
        val remote = SyncPayload(favorites = listOf(fav("smb://nas/b", now - 20), fav("smb://nas/shared", now - 5, alias = "new")))

        val merged = merge(local, remote)
        assertEquals(setOf("smb://nas/a", "smb://nas/b", "smb://nas/shared"), merged.favorites.map { it.fullUri }.toSet())
        assertEquals("new", merged.favorites.first { it.fullUri == "smb://nas/shared" }.alias)
    }

    @Test
    fun favoriteDeletedOnAnotherTvIsRemoved() {
        val local = SyncPayload(favorites = listOf(fav("smb://nas/a", addedAtMs = now - day)))
        val remote = SyncPayload(deletedFavorites = mapOf("smb://nas/a" to now - 1_000))

        val merged = merge(local, remote)
        assertTrue(merged.favorites.isEmpty())
        assertEquals(now - 1_000, merged.deletedFavorites["smb://nas/a"])
    }

    @Test
    fun favoriteReAddedAfterDeletionIsKept() {
        val local = SyncPayload(favorites = listOf(fav("smb://nas/a", addedAtMs = now)))
        val remote = SyncPayload(deletedFavorites = mapOf("smb://nas/a" to now - day))

        val merged = merge(local, remote)
        assertEquals(listOf("smb://nas/a"), merged.favorites.map { it.fullUri })
    }

    @Test
    fun localDeletionDropsRemoteFavorite() {
        val local = SyncPayload(deletedFavorites = mapOf("smb://nas/a" to now))
        val remote = SyncPayload(favorites = listOf(fav("smb://nas/a", addedAtMs = now - day)))

        assertTrue(merge(local, remote).favorites.isEmpty())
    }

    @Test
    fun tombstonesKeepNewestTimestampAndPruneOlderThan30Days() {
        val local = SyncPayload(deletedFavorites = mapOf("x" to now - 2 * day, "stale" to now - 31 * day))
        val remote = SyncPayload(deletedFavorites = mapOf("x" to now - 5 * day, "y" to now - day, "staleRemote" to now - 40 * day))

        val merged = merge(local, remote).deletedFavorites
        assertEquals(setOf("x", "y"), merged.keys)
        assertEquals(now - 2 * day, merged["x"])
    }

    @Test
    fun favoritesSortedBySortOrderThenNewestFirst() {
        val local = SyncPayload(
            favorites = listOf(
                fav("c", addedAtMs = now - 3, sortOrder = 1),
                fav("a", addedAtMs = now - 2, sortOrder = 0)
            )
        )
        val remote = SyncPayload(favorites = listOf(fav("b", addedAtMs = now - 1, sortOrder = 0)))

        assertEquals(listOf("b", "a", "c"), merge(local, remote).favorites.map { it.fullUri })
    }

    // ---- IPTV sets ----

    @Test
    fun iptvSetsAreUnioned() {
        val local = SyncPayload(
            pinnedIptvCountries = setOf("Canada"),
            pinnedIptvChannels = setOf("http://ch/1"),
            hiddenIptvChannels = setOf("http://ch/h1"),
            customIptvUrls = setOf("http://list/a.m3u")
        )
        val remote = SyncPayload(
            pinnedIptvCountries = setOf("Canada", "France"),
            pinnedIptvChannels = setOf("http://ch/2"),
            hiddenIptvChannels = setOf("http://ch/h2"),
            customIptvUrls = setOf("http://list/b.m3u")
        )

        val merged = merge(local, remote)
        assertEquals(setOf("Canada", "France"), merged.pinnedIptvCountries)
        assertEquals(setOf("http://ch/1", "http://ch/2"), merged.pinnedIptvChannels)
        assertEquals(setOf("http://ch/h1", "http://ch/h2"), merged.hiddenIptvChannels)
        assertEquals(setOf("http://list/a.m3u", "http://list/b.m3u"), merged.customIptvUrls)
    }

    // ---- Password ----

    @Test
    fun newerPasswordWins() {
        val local = SyncPayload(passwordProtectEnabled = true, appPassword = "1111", passwordUpdatedAtMs = now - day)
        val remote = SyncPayload(passwordProtectEnabled = true, appPassword = "2222", passwordUpdatedAtMs = now)
        val merged = merge(local, remote)
        assertEquals("2222", merged.appPassword)
        assertEquals(now, merged.passwordUpdatedAtMs)

        val mergedReverse = merge(remote, local)
        assertEquals("2222", mergedReverse.appPassword)
    }

    @Test
    fun freshTvAdoptsRemotePasswordWhenNeitherSideHasTimestamp() {
        val local = SyncPayload()
        val remote = SyncPayload(passwordProtectEnabled = true, appPassword = "1234", passwordUpdatedAtMs = 0L)

        val merged = merge(local, remote)
        assertTrue(merged.passwordProtectEnabled)
        assertEquals("1234", merged.appPassword)
        // A timestamp is stamped so the password propagates on the next sync
        assertTrue(merged.passwordUpdatedAtMs > 0L)
    }

    @Test
    fun noPasswordAnywhereStaysUnset() {
        val merged = merge(SyncPayload(), SyncPayload())
        assertFalse(merged.passwordProtectEnabled)
        assertEquals("", merged.appPassword)
        assertEquals(0L, merged.passwordUpdatedAtMs)
    }

    // ---- JSON round trip ----

    @Test
    fun serializeThenParseRoundTrips() {
        val payload = SyncPayload(
            version = 1,
            updatedAtMs = now,
            watchHistory = listOf(watch("smb://nas/Movies/Dune.mkv", lastPlayedMs = now, positionMs = 1234, completed = true, title = "Dune")),
            favorites = listOf(fav("smb://nas/Movies", addedAtMs = now - 10, sortOrder = 2, alias = "Movies")),
            deletedFavorites = mapOf("smb://nas/Old" to now - 100),
            pinnedIptvCountries = setOf("Canada"),
            pinnedIptvChannels = setOf("http://ch/1"),
            hiddenIptvChannels = setOf("http://ch/h"),
            customIptvUrls = setOf("http://list/a.m3u"),
            passwordProtectEnabled = true,
            appPassword = "4321",
            passwordUpdatedAtMs = now - 5
        )

        val parsed = MultiTvSyncManager.parsePayload(MultiTvSyncManager.serializePayload(payload))
        // Favorite ids are local DB ids and are not synced; everything else must survive.
        assertEquals(payload, parsed)
    }

    @Test
    fun parseToleratesMissingFieldsAndSkipsBlankEntries() {
        val json = """
            {
              "watchHistory": [
                {"uri": "smb://nas/a.mkv", "lastPlayedMs": 5},
                {"uri": ""},
                {"title": "no uri"}
              ],
              "favorites": [
                {"fullUri": "smb://nas/Movies"},
                {"alias": "missing uri"}
              ],
              "pinnedIptvCountries": ["Canada", ""]
            }
        """.trimIndent()

        val parsed = MultiTvSyncManager.parsePayload(json)
        assertEquals(1, parsed.watchHistory.size)
        val w = parsed.watchHistory[0]
        assertEquals("smb://nas/a.mkv", w.uri)
        assertEquals(5L, w.lastPlayedMs)
        assertEquals(-1L, w.serverId)
        assertFalse(w.completed)

        assertEquals(1, parsed.favorites.size)
        val f = parsed.favorites[0]
        assertEquals("SMB", f.protocol)
        assertTrue(f.isDirectory)
        assertEquals(0L, f.addedAtMs)

        assertEquals(setOf("Canada"), parsed.pinnedIptvCountries)
        assertTrue(parsed.deletedFavorites.isEmpty())
        assertEquals(1, parsed.version)
        assertEquals(0L, parsed.passwordUpdatedAtMs)
        assertTrue(parsed.customIptvUrls.isEmpty())
    }
}
