package com.avp.tv.data.sync

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.avp.tv.data.db.AvpDatabase
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.network.SmbBrowser
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

private const val SYNC_TAG = "AVP_SYNC"
private const val SYNC_FILENAME = "avp_sync.json"

private const val PAYLOAD_VERSION = 2

data class SyncPayload(
    val version: Int = PAYLOAD_VERSION,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val watchHistory: List<WatchHistoryEntity> = emptyList(),
    val deletedWatchHistory: Map<String, Long> = emptyMap(),
    val favorites: List<FavoriteEntity> = emptyList(),
    val deletedFavorites: Map<String, Long> = emptyMap(),
    val pinnedIptvCountries: Set<String> = emptySet(),
    val pinnedIptvChannels: Set<String> = emptySet(),
    val hiddenIptvChannels: Set<String> = emptySet(),
    val customIptvUrls: Set<String> = emptySet(),
    /** Last add/remove per item of each synced set, so removals propagate instead of being re-added by a union. */
    val setOps: Map<SyncedSet, Map<String, SetOp>> = emptyMap(),
    val passwordProtectEnabled: Boolean = false,
    val appPassword: String = "",
    val passwordUpdatedAtMs: Long = 0L
) {
    fun setFor(set: SyncedSet): Set<String> = when (set) {
        SyncedSet.PINNED_COUNTRIES -> pinnedIptvCountries
        SyncedSet.PINNED_CHANNELS -> pinnedIptvChannels
        SyncedSet.HIDDEN_CHANNELS -> hiddenIptvChannels
        SyncedSet.CUSTOM_URLS -> customIptvUrls
    }
}

data class SyncSummary(
    val watchHistoryCount: Int,
    val favoritesCount: Int,
    val pinnedCount: Int,
    val serverName: String
)

/**
 * Multi-TV household sync via an SMB router/NAS share (e.g. READYSHARE).
 * Stores a lightweight avp_sync.json file and merges Continue Watching timestamps,
 * Favorites, Pinned IPTV Countries/Channels, Hidden Channels, and Custom M3U URLs
 * without clobbering changes made on other TVs.
 */
class MultiTvSyncManager(
    private val db: AvpDatabase,
    private val settingsRepo: SettingsRepository,
    private val smbBrowser: SmbBrowser,
    journalFile: File
) {
    private val syncMutex = Mutex()
    private val journal = SyncJournal(journalFile)

    suspend fun recordFavoriteDeleted(fullUri: String): Unit = withContext(Dispatchers.IO) {
        journal.markFavoritesDeleted(listOf(fullUri), System.currentTimeMillis())
    }

    suspend fun recordFavoriteAdded(fullUri: String): Unit = withContext(Dispatchers.IO) {
        journal.clearFavoriteDeleted(fullUri)
    }

    suspend fun recordWatchHistoryDeleted(uri: String): Unit = recordWatchHistoryDeleted(listOf(uri))

    suspend fun recordWatchHistoryDeleted(uris: Collection<String>): Unit = withContext(Dispatchers.IO) {
        journal.markWatchHistoryDeleted(uris, System.currentTimeMillis())
    }

    suspend fun recordWatchHistoryUpdated(uri: String): Unit = withContext(Dispatchers.IO) {
        journal.clearWatchHistoryDeleted(uri)
    }

    /** Records that [items] were added to (present = true) or removed from (present = false) a synced set. */
    suspend fun recordSetChange(set: SyncedSet, items: Collection<String>, present: Boolean): Unit =
        withContext(Dispatchers.IO) {
            journal.recordSetOps(set, items, present, System.currentTimeMillis())
        }

    suspend fun resolveSyncServer(settings: AppSettings): NetworkServer? {
        val allServers = db.serverDao().getAll().map { it.toModel() }
        val smbServers = allServers.filter { it.protocol == NetworkProtocol.SMB }
        if (smbServers.isEmpty()) return null

        if (settings.syncServerId >= 0L) {
            smbServers.firstOrNull { it.id == settings.syncServerId }?.let { return it }
        }
        // Auto-detect READYSHARE first, else first saved SMB server
        return smbServers.firstOrNull {
            it.name.contains("READYSHARE", ignoreCase = true) ||
                it.host.contains("READYSHARE", ignoreCase = true)
        } ?: smbServers.first()
    }

    /**
     * Remaps a remote TV's auto-increment serverId to this TV's matching local server by
     * protocol + host (+ shareName when present), so synced items never point at the wrong server.
     */
    private fun remapLocalServerId(
        uriString: String,
        remoteServerId: Long,
        localServers: List<NetworkServer>
    ): Long {
        if (remoteServerId <= 0L) return remoteServerId
        val parsed = runCatching { Uri.parse(uriString) }.getOrNull() ?: return -1L
        val scheme = parsed.scheme?.lowercase() ?: return -1L
        val host = parsed.host?.lowercase() ?: return -1L
        val proto = when (scheme) {
            "smb" -> NetworkProtocol.SMB
            "ftp" -> NetworkProtocol.FTP
            "sftp" -> NetworkProtocol.SFTP
            "upnp" -> NetworkProtocol.UPNP
            "http", "https" -> NetworkProtocol.HTTP
            else -> return 0L
        }
        val firstSeg = parsed.path?.trim('/')?.substringBefore('/')?.lowercase().orEmpty()
        val hostMatches = localServers.filter { srv ->
            val protoMatches = if (proto == NetworkProtocol.HTTP) {
                srv.protocol == NetworkProtocol.HTTP || srv.protocol == NetworkProtocol.WEBDAV
            } else {
                srv.protocol == proto
            }
            val srvHost = srv.host.trim()
                .replace(SCHEME_REGEX, "")
                .trimEnd('/')
                .lowercase()
            protoMatches && srvHost == host
        }
        if (hostMatches.isEmpty()) return -1L
        if (firstSeg.isNotBlank()) {
            hostMatches.firstOrNull {
                it.shareName.trim('/', '\\').substringBefore('/').lowercase() == firstSeg
            }?.let { return it.id }
        }
        return hostMatches.first().id
    }

    suspend fun syncNow(settings: AppSettings): Result<SyncSummary> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val server = resolveSyncServer(settings)
                    ?: error(str(R.string.sync_no_smb_server))

                val folder = settings.syncFolderPath.trim().trim('/', '\\')
                val relativeFilePath = if (folder.isBlank()) SYNC_FILENAME else "$folder/$SYNC_FILENAME"

                // 1. Read remote avp_sync.json (null if first time). A damaged file (e.g. from an
                // interrupted write by an older app version) is replaced instead of failing every sync.
                val remoteJson = smbBrowser.readTextFile(server, relativeFilePath).getOrThrow()
                var remoteNeedsWrite = remoteJson.isNullOrBlank()
                val remote = if (remoteJson.isNullOrBlank()) {
                    SyncPayload()
                } else {
                    try {
                        parsePayload(remoteJson).also {
                            if (it.version != PAYLOAD_VERSION) remoteNeedsWrite = true
                        }
                    } catch (e: JSONException) {
                        Log.w(SYNC_TAG, "Remote $relativeFilePath is not valid JSON, rebuilding it: ${e.message}")
                        remoteNeedsWrite = true
                        SyncPayload()
                    }
                }

                // 2. Read fresh local snapshot AFTER slow SMB read so concurrent local edits are never clobbered
                val freshSettings = settingsRepo.settingsFlow.first()
                val localWatch = db.watchHistoryDao().getAll()
                val localFavs = db.favoriteDao().getAll()
                val localServers = db.serverDao().getAll().map { it.toModel() }
                val journalSnapshot = journal.snapshot()

                val local = SyncPayload(
                    updatedAtMs = System.currentTimeMillis(),
                    watchHistory = localWatch,
                    deletedWatchHistory = journalSnapshot.deletedWatchHistory,
                    favorites = localFavs,
                    deletedFavorites = journalSnapshot.deletedFavorites,
                    pinnedIptvCountries = freshSettings.pinnedIptvCountries,
                    pinnedIptvChannels = freshSettings.pinnedIptvChannels,
                    hiddenIptvChannels = freshSettings.hiddenIptvChannels,
                    customIptvUrls = freshSettings.customIptvUrls,
                    setOps = journalSnapshot.setOps,
                    passwordProtectEnabled = freshSettings.passwordProtectEnabled,
                    appPassword = freshSettings.appPassword,
                    passwordUpdatedAtMs = freshSettings.passwordUpdatedAtMs
                )

                // 3. Merge local + remote
                val merged = mergePayloads(local, remote)

                // 4. Write merged JSON back to SMB share ONLY if remote was missing/corrupt or changed
                if (remoteNeedsWrite || hasMeaningfulDiff(remote, merged)) {
                    val serialized = serializePayload(merged)
                    smbBrowser.writeTextFile(server, relativeFilePath, serialized).getOrThrow()
                }

                // 5. Apply merged state atomically to local DB & DataStore, re-merging against
                // any local edits that happened while writeTextFile was in flight.
                val liveJournal = journal.snapshot()
                val finalMerged = db.withTransaction {
                    val liveWatch = db.watchHistoryDao().getAll()
                    val liveFavs = db.favoriteDao().getAll()
                    val liveLocal = SyncPayload(
                        updatedAtMs = System.currentTimeMillis(),
                        watchHistory = liveWatch,
                        deletedWatchHistory = liveJournal.deletedWatchHistory,
                        favorites = liveFavs,
                        deletedFavorites = liveJournal.deletedFavorites,
                        pinnedIptvCountries = freshSettings.pinnedIptvCountries,
                        pinnedIptvChannels = freshSettings.pinnedIptvChannels,
                        hiddenIptvChannels = freshSettings.hiddenIptvChannels,
                        customIptvUrls = freshSettings.customIptvUrls,
                        setOps = liveJournal.setOps,
                        passwordProtectEnabled = freshSettings.passwordProtectEnabled,
                        appPassword = freshSettings.appPassword,
                        passwordUpdatedAtMs = freshSettings.passwordUpdatedAtMs
                    )
                    val reconciled = mergePayloads(liveLocal, merged)

                    val existingLiveWatchByUri = liveWatch.associateBy { it.uri }
                    val reconciledWatchUris = reconciled.watchHistory.map { it.uri }.toSet()
                    val existingLiveFavsByUri = liveFavs.associateBy { it.fullUri }
                    val reconciledFavUris = reconciled.favorites.map { it.fullUri }.toSet()

                    for (localEntry in liveWatch) {
                        if (localEntry.uri !in reconciledWatchUris) {
                            db.watchHistoryDao().deleteByUri(localEntry.uri)
                        }
                    }
                    for (entry in reconciled.watchHistory) {
                        val localEntry = existingLiveWatchByUri[entry.uri]
                        val resolvedServerId = localEntry?.serverId
                            ?: remapLocalServerId(entry.uri, entry.serverId, localServers)
                        val updated = entry.copy(serverId = resolvedServerId)
                        if (updated != localEntry) {
                            db.watchHistoryDao().upsert(updated)
                        }
                    }

                    // Remove favorites deleted on another TV
                    for (localFav in liveFavs) {
                        if (localFav.fullUri !in reconciledFavUris) {
                            db.favoriteDao().deleteByUri(localFav.fullUri)
                        }
                    }
                    // Insert favorites added on another TV, and apply renames/reorders made on another TV
                    for (fav in reconciled.favorites) {
                        val localFav = existingLiveFavsByUri[fav.fullUri]
                        if (localFav == null) {
                            val resolvedServerId = remapLocalServerId(fav.fullUri, fav.serverId, localServers)
                            db.favoriteDao().insert(fav.copy(id = 0, serverId = resolvedServerId))
                        } else {
                            // Server ids are assigned per TV, so keep this TV's own id and serverId
                            val updated = fav.copy(id = localFav.id, serverId = localFav.serverId)
                            if (updated != localFav) {
                                db.favoriteDao().update(updated)
                            }
                        }
                    }
                    reconciled
                }

                // Re-merge DataStore sets & password against latest settings so in-flight edits aren't lost
                val liveSettings = settingsRepo.settingsFlow.first()
                val liveSetsLocal = SyncPayload(
                    pinnedIptvCountries = liveSettings.pinnedIptvCountries,
                    pinnedIptvChannels = liveSettings.pinnedIptvChannels,
                    hiddenIptvChannels = liveSettings.hiddenIptvChannels,
                    customIptvUrls = liveSettings.customIptvUrls,
                    setOps = journal.snapshot().setOps,
                    passwordProtectEnabled = liveSettings.passwordProtectEnabled,
                    appPassword = liveSettings.appPassword,
                    passwordUpdatedAtMs = liveSettings.passwordUpdatedAtMs
                )
                val finalSettings = mergePayloads(liveSetsLocal, merged)

                if (finalSettings.pinnedIptvCountries != liveSettings.pinnedIptvCountries ||
                    finalSettings.pinnedIptvChannels != liveSettings.pinnedIptvChannels ||
                    finalSettings.hiddenIptvChannels != liveSettings.hiddenIptvChannels ||
                    finalSettings.customIptvUrls != liveSettings.customIptvUrls
                ) {
                    settingsRepo.applySyncedSets(
                        pinnedCountries = finalSettings.pinnedIptvCountries,
                        pinnedChannels = finalSettings.pinnedIptvChannels,
                        hiddenChannels = finalSettings.hiddenIptvChannels,
                        customIptvUrls = finalSettings.customIptvUrls
                    )
                }
                if (finalSettings.passwordUpdatedAtMs > 0L && (
                        finalSettings.passwordProtectEnabled != liveSettings.passwordProtectEnabled ||
                            finalSettings.appPassword != liveSettings.appPassword ||
                            finalSettings.passwordUpdatedAtMs != liveSettings.passwordUpdatedAtMs
                        )
                ) {
                    settingsRepo.applySyncedPassword(
                        enabled = finalSettings.passwordProtectEnabled,
                        password = finalSettings.appPassword,
                        updatedAtMs = finalSettings.passwordUpdatedAtMs
                    )
                }
                settingsRepo.setLastSyncMs(System.currentTimeMillis())

                Log.d(
                    SYNC_TAG,
                    "Synced with ${server.name}/$relativeFilePath: ${finalMerged.watchHistory.size} history, ${finalMerged.favorites.size} favs"
                )
                Result.success(
                    SyncSummary(
                        watchHistoryCount = finalMerged.watchHistory.size,
                        favoritesCount = finalMerged.favorites.size,
                        pinnedCount = finalSettings.pinnedIptvCountries.size + finalSettings.pinnedIptvChannels.size,
                        serverName = server.name
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }
    }

    companion object {
        private val SCHEME_REGEX = Regex("^(smb|ftp|sftp|http|https|upnp)://", RegexOption.IGNORE_CASE)

        /** Compares two payloads ignoring updatedAtMs, Room auto-ids, and TV-local serverIds. */
        fun hasMeaningfulDiff(a: SyncPayload, b: SyncPayload): Boolean {
            if (a.pinnedIptvCountries != b.pinnedIptvCountries ||
                a.pinnedIptvChannels != b.pinnedIptvChannels ||
                a.hiddenIptvChannels != b.hiddenIptvChannels ||
                a.customIptvUrls != b.customIptvUrls ||
                a.deletedWatchHistory != b.deletedWatchHistory ||
                a.deletedFavorites != b.deletedFavorites ||
                a.setOps != b.setOps ||
                a.passwordProtectEnabled != b.passwordProtectEnabled ||
                a.appPassword != b.appPassword ||
                a.passwordUpdatedAtMs != b.passwordUpdatedAtMs
            ) return true
            if (a.watchHistory.size != b.watchHistory.size || a.favorites.size != b.favorites.size) return true
            val normWatchA = a.watchHistory.associate { it.uri to it.copy(serverId = 0L) }
            val normWatchB = b.watchHistory.associate { it.uri to it.copy(serverId = 0L) }
            if (normWatchA != normWatchB) return true
            val normFavA = a.favorites.associate { it.fullUri to it.copy(id = 0L, serverId = 0L) }
            val normFavB = b.favorites.associate { it.fullUri to it.copy(id = 0L, serverId = 0L) }
            return normFavA != normFavB
        }

        fun mergePayloads(local: SyncPayload, remote: SyncPayload): SyncPayload {
            // Merge watch history: keep newest lastPlayedMs per URI
            // Merge tombstones for deleted watch history (keep newest deletion timestamp, prune >30 days old)
            val cutoffMs = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
            val deletedWatchMap = HashMap<String, Long>()
            for ((uri, ts) in remote.deletedWatchHistory) {
                if (ts >= cutoffMs) deletedWatchMap[uri] = ts
            }
            for ((uri, ts) in local.deletedWatchHistory) {
                val existing = deletedWatchMap[uri] ?: 0L
                if (ts > existing && ts >= cutoffMs) deletedWatchMap[uri] = ts
            }

            // Merge watch history by URI, skipping entries deleted more recently than lastPlayedMs
            val watchMap = LinkedHashMap<String, WatchHistoryEntity>()
            for (item in remote.watchHistory) {
                val deletedAt = deletedWatchMap[item.uri] ?: 0L
                if (item.lastPlayedMs >= deletedAt) {
                    watchMap[item.uri] = item
                }
            }
            for (item in local.watchHistory) {
                val deletedAt = deletedWatchMap[item.uri] ?: 0L
                if (item.lastPlayedMs >= deletedAt) {
                    val existing = watchMap[item.uri]
                    if (existing == null ||
                        item.lastPlayedMs > existing.lastPlayedMs ||
                        (item.lastPlayedMs == existing.lastPlayedMs &&
                            ((item.completed && !existing.completed) ||
                                (item.completed == existing.completed && item.positionMs > existing.positionMs)))
                    ) {
                        watchMap[item.uri] = item
                    }
                }
            }
            val mergedWatch = watchMap.values
                .sortedByDescending { it.lastPlayedMs }
                .take(200)

            // Merge tombstones for deleted favorites (keep newest deletion timestamp, prune >30 days old)
            val deletedMap = HashMap<String, Long>()
            for ((uri, ts) in remote.deletedFavorites) {
                if (ts >= cutoffMs) deletedMap[uri] = ts
            }
            for ((uri, ts) in local.deletedFavorites) {
                val existing = deletedMap[uri] ?: 0L
                if (ts > existing && ts >= cutoffMs) deletedMap[uri] = ts
            }

            // Merge favorites by fullUri, skipping those deleted more recently than last added/edited;
            // the most recently added/edited copy wins so renames propagate.
            val favMap = LinkedHashMap<String, FavoriteEntity>()
            for (fav in remote.favorites) {
                val deletedAt = deletedMap[fav.fullUri] ?: 0L
                if (fav.modifiedAtMs >= deletedAt) {
                    favMap[fav.fullUri] = fav
                }
            }
            for (fav in local.favorites) {
                val deletedAt = deletedMap[fav.fullUri] ?: 0L
                if (fav.modifiedAtMs >= deletedAt) {
                    val existing = favMap[fav.fullUri]
                    if (existing == null || fav.modifiedAtMs > existing.modifiedAtMs) {
                        favMap[fav.fullUri] = fav
                    }
                }
            }

            // Merge synced sets: the latest add/remove per item wins; items with no recorded
            // operation (legacy data) are kept if either side has them.
            val mergedSetOps = SyncedSet.entries.associateWith { set ->
                mergeSetOps(local.setOps[set].orEmpty(), remote.setOps[set].orEmpty(), cutoffMs)
            }
            fun mergedSet(set: SyncedSet): Set<String> =
                applySetOps(local.setFor(set) + remote.setFor(set), mergedSetOps.getValue(set))

            val useRemotePassword = remote.passwordUpdatedAtMs > local.passwordUpdatedAtMs ||
                (local.passwordUpdatedAtMs == 0L && remote.passwordUpdatedAtMs == 0L &&
                    !local.passwordProtectEnabled && local.appPassword.isBlank() &&
                    (remote.passwordProtectEnabled || remote.appPassword.isNotBlank()))

            val syncedPasswordEnabled = if (useRemotePassword) remote.passwordProtectEnabled else local.passwordProtectEnabled
            val syncedAppPassword = if (useRemotePassword) remote.appPassword else local.appPassword
            val syncedPasswordUpdatedAt = maxOf(local.passwordUpdatedAtMs, remote.passwordUpdatedAtMs).let {
                if (it == 0L && (syncedPasswordEnabled || syncedAppPassword.isNotBlank())) System.currentTimeMillis() else it
            }

            return SyncPayload(
                version = PAYLOAD_VERSION,
                updatedAtMs = System.currentTimeMillis(),
                watchHistory = mergedWatch,
                deletedWatchHistory = deletedWatchMap,
                favorites = favMap.values.sortedWith(compareBy<FavoriteEntity> { it.sortOrder }.thenByDescending { it.addedAtMs }),
                deletedFavorites = deletedMap,
                pinnedIptvCountries = mergedSet(SyncedSet.PINNED_COUNTRIES),
                pinnedIptvChannels = mergedSet(SyncedSet.PINNED_CHANNELS),
                hiddenIptvChannels = mergedSet(SyncedSet.HIDDEN_CHANNELS),
                customIptvUrls = mergedSet(SyncedSet.CUSTOM_URLS),
                setOps = mergedSetOps.filterValues { it.isNotEmpty() },
                passwordProtectEnabled = syncedPasswordEnabled,
                appPassword = syncedAppPassword,
                passwordUpdatedAtMs = syncedPasswordUpdatedAt
            )
        }

        /** Keeps the newest operation per item (a removal wins a timestamp tie) and drops ones older than [cutoffMs]. */
        fun mergeSetOps(a: Map<String, SetOp>, b: Map<String, SetOp>, cutoffMs: Long): Map<String, SetOp> {
            val out = HashMap<String, SetOp>()
            for (source in listOf(a, b)) {
                for ((item, op) in source) {
                    if (op.atMs < cutoffMs) continue
                    val existing = out[item]
                    if (existing == null || op.atMs > existing.atMs || (op.atMs == existing.atMs && !op.present)) {
                        out[item] = op
                    }
                }
            }
            return out
        }

        fun applySetOps(candidates: Set<String>, ops: Map<String, SetOp>): Set<String> {
            val result = LinkedHashSet<String>()
            for (item in candidates) {
                if (ops[item]?.present != false) result.add(item)
            }
            for ((item, op) in ops) {
                if (op.present) result.add(item)
            }
            return result
        }

        fun serializeSetOps(ops: Map<String, SetOp>): JSONObject {
            val obj = JSONObject()
            for ((item, op) in ops) {
                obj.put(item, JSONObject().apply {
                    put("present", op.present)
                    put("atMs", op.atMs)
                })
            }
            return obj
        }

        fun parseSetOps(obj: JSONObject): Map<String, SetOp> {
            val out = HashMap<String, SetOp>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val item = keys.next()
                val opObj = obj.optJSONObject(item) ?: continue
                if (item.isBlank()) continue
                out[item] = SetOp(
                    present = opObj.optBoolean("present", true),
                    atMs = opObj.optLong("atMs", 0L)
                )
            }
            return out
        }

        fun serializePayload(payload: SyncPayload): String {
            val root = JSONObject()
            root.put("version", payload.version)
            root.put("updatedAtMs", payload.updatedAtMs)

            val watchArr = JSONArray()
            for (w in payload.watchHistory) {
                watchArr.put(
                    JSONObject().apply {
                        put("uri", w.uri)
                        put("title", w.title)
                        put("serverId", w.serverId)
                        put("parentPath", w.parentPath)
                        put("positionMs", w.positionMs)
                        put("durationMs", w.durationMs)
                        put("lastPlayedMs", w.lastPlayedMs)
                        put("completed", w.completed)
                    }
                )
            }
            root.put("watchHistory", watchArr)

            val favArr = JSONArray()
            for (f in payload.favorites) {
                favArr.put(
                    JSONObject().apply {
                        put("alias", f.alias)
                        put("serverId", f.serverId)
                        put("path", f.path)
                        put("fullUri", f.fullUri)
                        put("protocol", f.protocol)
                        put("isDirectory", f.isDirectory)
                        put("sortOrder", f.sortOrder)
                        put("addedAtMs", f.addedAtMs)
                        put("updatedAtMs", f.updatedAtMs)
                    }
                )
            }
            root.put("favorites", favArr)

            val delWatchObj = JSONObject()
            for ((uri, ts) in payload.deletedWatchHistory) {
                delWatchObj.put(uri, ts)
            }
            root.put("deletedWatchHistory", delWatchObj)

            val delObj = JSONObject()
            for ((uri, ts) in payload.deletedFavorites) {
                delObj.put(uri, ts)
            }
            root.put("deletedFavorites", delObj)

            root.put("pinnedIptvCountries", JSONArray(payload.pinnedIptvCountries.toList()))
            root.put("pinnedIptvChannels", JSONArray(payload.pinnedIptvChannels.toList()))
            root.put("hiddenIptvChannels", JSONArray(payload.hiddenIptvChannels.toList()))
            root.put("customIptvUrls", JSONArray(payload.customIptvUrls.toList()))
            val setOpsObj = JSONObject()
            for ((set, ops) in payload.setOps) {
                if (ops.isNotEmpty()) setOpsObj.put(set.key, serializeSetOps(ops))
            }
            root.put("setOps", setOpsObj)
            root.put("passwordProtectEnabled", payload.passwordProtectEnabled)
            root.put("appPassword", payload.appPassword)
            root.put("passwordUpdatedAtMs", payload.passwordUpdatedAtMs)
            return root.toString(2)
        }

        fun parsePayload(jsonText: String): SyncPayload {
            val root = JSONObject(jsonText)

            val watchList = mutableListOf<WatchHistoryEntity>()
            root.optJSONArray("watchHistory")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uri = obj.optString("uri", "")
                    if (uri.isBlank()) continue
                    watchList.add(
                        WatchHistoryEntity(
                            uri = uri,
                            title = obj.optString("title", ""),
                            serverId = obj.optLong("serverId", -1L),
                            parentPath = obj.optString("parentPath", ""),
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            lastPlayedMs = obj.optLong("lastPlayedMs", 0L),
                            completed = obj.optBoolean("completed", false)
                        )
                    )
                }
            }

            val favList = mutableListOf<FavoriteEntity>()
            root.optJSONArray("favorites")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fullUri = obj.optString("fullUri", "")
                    if (fullUri.isBlank()) continue
                    favList.add(
                        FavoriteEntity(
                            alias = obj.optString("alias", ""),
                            serverId = obj.optLong("serverId", -1L),
                            path = obj.optString("path", ""),
                            fullUri = fullUri,
                            protocol = obj.optString("protocol", "SMB"),
                            isDirectory = obj.optBoolean("isDirectory", true),
                            sortOrder = obj.optInt("sortOrder", 0),
                            addedAtMs = obj.optLong("addedAtMs", 0L),
                            updatedAtMs = obj.optLong("updatedAtMs", 0L)
                        )
                    )
                }
            }

            val deletedWatchMap = HashMap<String, Long>()
            root.optJSONObject("deletedWatchHistory")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    deletedWatchMap[k] = obj.optLong(k, 0L)
                }
            }

            val deletedMap = HashMap<String, Long>()
            root.optJSONObject("deletedFavorites")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    deletedMap[k] = obj.optLong(k, 0L)
                }
            }

            fun JSONObject.optStringSet(key: String): Set<String> {
                val arr = optJSONArray(key) ?: return emptySet()
                val set = LinkedHashSet<String>(arr.length())
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "")
                    if (v.isNotBlank()) set.add(v)
                }
                return set
            }

            val setOps = HashMap<SyncedSet, Map<String, SetOp>>()
            root.optJSONObject("setOps")?.let { opsRoot ->
                for (set in SyncedSet.entries) {
                    opsRoot.optJSONObject(set.key)?.let { setOps[set] = parseSetOps(it) }
                }
            }

            return SyncPayload(
                version = root.optInt("version", 1),
                updatedAtMs = root.optLong("updatedAtMs", 0L),
                watchHistory = watchList,
                deletedWatchHistory = deletedWatchMap,
                favorites = favList,
                deletedFavorites = deletedMap,
                pinnedIptvCountries = root.optStringSet("pinnedIptvCountries"),
                pinnedIptvChannels = root.optStringSet("pinnedIptvChannels"),
                hiddenIptvChannels = root.optStringSet("hiddenIptvChannels"),
                customIptvUrls = root.optStringSet("customIptvUrls"),
                setOps = setOps,
                passwordProtectEnabled = root.optBoolean("passwordProtectEnabled", false),
                appPassword = root.optString("appPassword", ""),
                passwordUpdatedAtMs = root.optLong("passwordUpdatedAtMs", 0L)
            )
        }
    }
}
