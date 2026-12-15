package com.avp.tv

import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.sync.MultiTvSyncManager
import com.avp.tv.data.sync.SetOp
import com.avp.tv.data.sync.SyncPayload
import com.avp.tv.data.sync.SyncedSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {

    @Test
    fun incompleteAndNewerSnapshotsCannotReplaceLocalData() {
        assertTrue(runCatching { MultiTvSyncManager.parsePayload("{}") }.isFailure)
        val newer = MultiTvSyncManager.serializePayload(SyncPayload(version = 99))
        assertTrue(runCatching { MultiTvSyncManager.parsePayload(newer) }.isFailure)
    }

    @Test
    fun retentionDoesNotTurnOldEntriesIntoDeletions() {
        val entries = (1..1200).map { watch("movie-$it", now - it) }
        val merged = MultiTvSyncManager.mergePayloads(
            SyncPayload(watchHistory = entries.take(600)),
            SyncPayload(watchHistory = entries.drop(600))
        )
        assertEquals(entries, merged.watchHistory)
    }

    private val now = System.currentTimeMillis()

    private fun fav(uri: String, alias: String = uri, addedAt: Long = now - 10_000, updatedAt: Long = 0L) =
        FavoriteEntity(
            alias = alias,
            serverId = 1L,
            path = uri,
            fullUri = uri,
            protocol = "SMB",
            addedAtMs = addedAt,
            updatedAtMs = updatedAt
        )

    private fun watch(uri: String, lastPlayed: Long) = WatchHistoryEntity(
        uri = uri,
        title = uri,
        serverId = 1L,
        parentPath = "",
        positionMs = 1_000L,
        durationMs = 10_000L,
        lastPlayedMs = lastPlayed
    )

    @Test
    fun unhidingOnOneTvIsNotUndoneByAnotherTvsCopy() {
        // Remote (other TV) still has the channel hidden from before; this TV unhid it afterwards.
        val remote = SyncPayload(
            hiddenIptvChannels = setOf("ch1", "ch2"),
            setOps = mapOf(SyncedSet.HIDDEN_CHANNELS to mapOf("ch1" to SetOp(true, now - 60_000)))
        )
        val local = SyncPayload(
            hiddenIptvChannels = setOf("ch2"),
            setOps = mapOf(SyncedSet.HIDDEN_CHANNELS to mapOf("ch1" to SetOp(false, now - 1_000)))
        )
        val merged = MultiTvSyncManager.mergePayloads(local, remote)
        assertEquals(setOf("ch2"), merged.hiddenIptvChannels)
        assertEquals(false, merged.setOps[SyncedSet.HIDDEN_CHANNELS]?.get("ch1")?.present)
    }

    @Test
    fun reAddingAfterRemovalOnAnotherTvWins() {
        val remote = SyncPayload(
            pinnedIptvCountries = emptySet(),
            setOps = mapOf(SyncedSet.PINNED_COUNTRIES to mapOf("France" to SetOp(false, now - 60_000)))
        )
        val local = SyncPayload(
            pinnedIptvCountries = setOf("France"),
            setOps = mapOf(SyncedSet.PINNED_COUNTRIES to mapOf("France" to SetOp(true, now - 1_000)))
        )
        assertEquals(setOf("France"), MultiTvSyncManager.mergePayloads(local, remote).pinnedIptvCountries)
        // Same result regardless of which side is local
        assertEquals(setOf("France"), MultiTvSyncManager.mergePayloads(remote, local).pinnedIptvCountries)
    }

    @Test
    fun setItemsWithoutRecordedOpsAreStillUnioned() {
        // Data written by an older app version has no setOps
        val remote = SyncPayload(pinnedIptvChannels = setOf("a"))
        val local = SyncPayload(pinnedIptvChannels = setOf("b"))
        assertEquals(setOf("a", "b"), MultiTvSyncManager.mergePayloads(local, remote).pinnedIptvChannels)
    }

    @Test
    fun setOpsOlderThanRetentionArePruned() {
        val old = now - 31L * 24 * 60 * 60 * 1000
        val ops = MultiTvSyncManager.mergeSetOps(
            mapOf("x" to SetOp(false, old)),
            mapOf("y" to SetOp(true, now)),
            cutoffMs = now - 30L * 24 * 60 * 60 * 1000
        )
        assertEquals(setOf("y"), ops.keys)
    }

    @Test
    fun favoriteRenameOnOneTvPropagates() {
        val remote = SyncPayload(favorites = listOf(fav("smb://nas/movies", alias = "Movies")))
        val local = SyncPayload(favorites = listOf(fav("smb://nas/movies", alias = "Films", updatedAt = now - 1_000)))
        val merged = MultiTvSyncManager.mergePayloads(local, remote)
        assertEquals("Films", merged.favorites.single().alias)
        // And the rename also wins when it arrives as the remote copy
        assertEquals("Films", MultiTvSyncManager.mergePayloads(remote, local).favorites.single().alias)
    }

    @Test
    fun deletedFavoriteStaysDeleted() {
        val remote = SyncPayload(favorites = listOf(fav("smb://nas/old", addedAt = now - 60_000)))
        val local = SyncPayload(deletedFavorites = mapOf("smb://nas/old" to now - 1_000))
        val merged = MultiTvSyncManager.mergePayloads(local, remote)
        assertTrue(merged.favorites.isEmpty())
        assertTrue("smb://nas/old" in merged.deletedFavorites)
    }

    @Test
    fun deletedWatchHistoryStaysDeletedUnlessPlayedAgain() {
        val remote = SyncPayload(
            watchHistory = listOf(watch("smb://nas/a.mkv", now - 60_000), watch("smb://nas/b.mkv", now - 500))
        )
        val local = SyncPayload(
            deletedWatchHistory = mapOf("smb://nas/a.mkv" to now - 1_000, "smb://nas/b.mkv" to now - 1_000)
        )
        val merged = MultiTvSyncManager.mergePayloads(local, remote)
        // a was deleted after it was last played; b was played again after the deletion
        assertEquals(listOf("smb://nas/b.mkv"), merged.watchHistory.map { it.uri })
    }

    @Test
    fun payloadRoundTripsThroughJson() {
        val payload = SyncPayload(
            watchHistory = listOf(watch("smb://nas/a.mkv", now)),
            favorites = listOf(fav("smb://nas/movies", alias = "Films", updatedAt = now)),
            deletedFavorites = mapOf("smb://nas/gone" to now),
            hiddenIptvChannels = setOf("ch2"),
            setOps = mapOf(SyncedSet.HIDDEN_CHANNELS to mapOf("ch1" to SetOp(false, now)))
        )
        val parsed = MultiTvSyncManager.parsePayload(MultiTvSyncManager.serializePayload(payload))
        assertEquals(payload.watchHistory, parsed.watchHistory)
        assertEquals(payload.favorites, parsed.favorites)
        assertEquals(payload.deletedFavorites, parsed.deletedFavorites)
        assertEquals(payload.hiddenIptvChannels, parsed.hiddenIptvChannels)
        assertEquals(payload.setOps, parsed.setOps)
    }
}
