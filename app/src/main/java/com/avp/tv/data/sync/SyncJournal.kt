package com.avp.tv.data.sync

import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.EnumMap

/** The string sets that Multi-TV Sync shares between TVs. [key] is the JSON field name in avp_sync.json. */
enum class SyncedSet(val key: String) {
    PINNED_COUNTRIES("pinnedIptvCountries"),
    PINNED_CHANNELS("pinnedIptvChannels"),
    HIDDEN_CHANNELS("hiddenIptvChannels"),
    CUSTOM_URLS("customIptvUrls")
}

/** Last add (present = true) or remove (present = false) of one item in a [SyncedSet]. */
data class SetOp(val present: Boolean, val atMs: Long)

/**
 * Local, disk-backed record of changes that sync must propagate to other TVs:
 * deleted favorites / watch history (tombstones) and add/remove operations on synced sets.
 *
 * Kept on disk so a deletion made just before the app is killed (or while the share is offline)
 * is not lost and resurrected by the next sync. Entries older than [RETENTION_MS] are pruned,
 * matching the tombstone retention used in the shared sync file.
 *
 * All methods do blocking file I/O; call them off the main thread.
 */
class SyncJournal(private val file: File) {

    data class Snapshot(
        val deletedFavorites: Map<String, Long>,
        val deletedWatchHistory: Map<String, Long>,
        val setOps: Map<SyncedSet, Map<String, SetOp>>
    )

    private val lock = Any()
    private var loaded = false
    private val deletedFavorites = HashMap<String, Long>()
    private val deletedWatchHistory = HashMap<String, Long>()
    private val setOps = EnumMap<SyncedSet, HashMap<String, SetOp>>(SyncedSet::class.java)

    fun snapshot(): Snapshot = synchronized(lock) {
        ensureLoadedLocked()
        Snapshot(
            deletedFavorites = HashMap(deletedFavorites),
            deletedWatchHistory = HashMap(deletedWatchHistory),
            setOps = setOps.mapValues { (_, ops) -> HashMap(ops) }
        )
    }

    fun markFavoritesDeleted(uris: Collection<String>, atMs: Long): Unit = mutate {
        var changed = false
        for (uri in uris) {
            deletedFavorites[uri] = atMs
            changed = true
        }
        changed
    }

    fun clearFavoriteDeleted(uri: String): Unit = mutate { deletedFavorites.remove(uri) != null }

    fun markWatchHistoryDeleted(uris: Collection<String>, atMs: Long): Unit = mutate {
        var changed = false
        for (uri in uris) {
            deletedWatchHistory[uri] = atMs
            changed = true
        }
        changed
    }

    fun clearWatchHistoryDeleted(uri: String): Unit = mutate { deletedWatchHistory.remove(uri) != null }

    fun recordSetOps(set: SyncedSet, items: Collection<String>, present: Boolean, atMs: Long): Unit = mutate {
        if (items.isEmpty()) return@mutate false
        val ops = setOps.getOrPut(set) { HashMap() }
        for (item in items) {
            ops[item] = SetOp(present, atMs)
        }
        true
    }

    private inline fun mutate(block: () -> Boolean) {
        synchronized(lock) {
            ensureLoadedLocked()
            if (block()) {
                persistLocked()
            }
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            root.optJSONObject("deletedFavorites")?.let { readLongMap(it, deletedFavorites) }
            root.optJSONObject("deletedWatchHistory")?.let { readLongMap(it, deletedWatchHistory) }
            root.optJSONObject("setOps")?.let { opsRoot ->
                for (set in SyncedSet.entries) {
                    val obj = opsRoot.optJSONObject(set.key) ?: continue
                    setOps[set] = HashMap(MultiTvSyncManager.parseSetOps(obj))
                }
            }
            pruneLocked()
        }.onFailure {
            Log.w(JOURNAL_TAG, "Ignoring unreadable sync journal: ${it.message}")
        }
    }

    private fun pruneLocked() {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        deletedFavorites.values.removeAll { it < cutoff }
        deletedWatchHistory.values.removeAll { it < cutoff }
        setOps.values.forEach { ops -> ops.values.removeAll { it.atMs < cutoff } }
    }

    private fun persistLocked() {
        pruneLocked()
        runCatching {
            val root = JSONObject()
            root.put("deletedFavorites", JSONObject(deletedFavorites as Map<*, *>))
            root.put("deletedWatchHistory", JSONObject(deletedWatchHistory as Map<*, *>))
            val opsRoot = JSONObject()
            for ((set, ops) in setOps) {
                opsRoot.put(set.key, MultiTvSyncManager.serializeSetOps(ops))
            }
            root.put("setOps", opsRoot)

            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure {
            Log.w(JOURNAL_TAG, "Failed to persist sync journal: ${it.message}")
        }
    }

    private fun readLongMap(obj: JSONObject, into: MutableMap<String, Long>) {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            into[k] = obj.optLong(k, 0L)
        }
    }

    companion object {
        private const val JOURNAL_TAG = "AVP_SYNC_JOURNAL"
        const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
