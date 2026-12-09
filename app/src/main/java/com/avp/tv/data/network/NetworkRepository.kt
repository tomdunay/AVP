package com.avp.tv.data.network

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.util.Log
import kotlinx.coroutines.CancellationException
import com.avp.tv.data.cache.DirectoryLruCache
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.SortOrder
import java.util.concurrent.ConcurrentHashMap

private const val REPO_TAG = "AVP_NET_REPO"

/**
 * Unified network browsing repository with in-memory LRU caching,
 * fast SMBJ directory listing with remembered LibVLC fallback (for SMBv1 / NetBIOS),
 * full UPnP/DLNA/FTP/SFTP/HTTP browsing via LibVLC, natural sorting, and sidecar subtitles.
 */
class NetworkRepository(
    private val smbBrowser: SmbBrowser,
    private val libVlcBrowser: LibVlcBrowser,
    val directoryCache: DirectoryLruCache = DirectoryLruCache(maxEntries = 128)
) {
    // Remembers hosts where SMBJ cannot connect (e.g. NetBIOS-only names like READYSHARE or SMBv1)
    // so subsequent folder clicks skip SMBJ immediately in 0ms instead of waiting for a timeout!
    private val smbjUnavailableHosts = ConcurrentHashMap.newKeySet<String>()

    fun cacheKey(server: NetworkServer, relativePath: String, directUri: String? = null): String =
        if (!directUri.isNullOrBlank()) {
            "uri:${server.id}:${directUri.trimEnd('/')}"
        } else {
            "${server.id}:${server.protocol.name}:${server.host.lowercase()}:${server.shareName}:${relativePath.trim('/')}"
        }

    fun getCachedEntry(
        server: NetworkServer,
        relativePath: String,
        directUri: String? = null
    ): DirectoryLruCache.CachedDirectory? =
        directoryCache.get(cacheKey(server, relativePath, directUri))

    fun getCached(server: NetworkServer, relativePath: String, directUri: String? = null): List<NetworkFileItem>? =
        getCachedEntry(server, relativePath, directUri)?.items

    suspend fun listDirectory(
        server: NetworkServer,
        relativePath: String,
        directUri: String? = null,
        forceRefresh: Boolean = false
    ): Result<List<NetworkFileItem>> {
        val key = cacheKey(server, relativePath, directUri)
        if (!forceRefresh) {
            directoryCache.get(key)?.let { cached ->
                return Result.success(cached.items)
            }
        }

        return runCatching {
            val rawItems = when (server.protocol) {
                NetworkProtocol.SMB -> {
                    val hostKey = "${server.host.trim().lowercase()}:${server.port}"
                    val (shareName, _) = smbBrowser.resolveShareAndPath(server, relativePath)
                    if (shareName.isNotBlank() && hostKey !in smbjUnavailableHosts) {
                        runCatching {
                            smbBrowser.listDirectory(server, relativePath)
                        }.getOrElse { smbErr ->
                            if (smbErr is CancellationException) throw smbErr
                            Log.w(REPO_TAG, "SMBJ failed for $hostKey (${smbErr.message}), remembering LibVLC-only")
                            smbjUnavailableHosts.add(hostKey)
                            val fallbackUri = directUri?.takeIf { it.isNotBlank() }
                                ?: FileFormatUtils.buildVlcUri(server, relativePath)
                            libVlcBrowser.listUri(server, relativePath, fallbackUri)
                        }
                    } else {
                        val targetUri = directUri?.takeIf { it.isNotBlank() }
                            ?: FileFormatUtils.buildVlcUri(server, relativePath)
                        libVlcBrowser.listUri(server, relativePath, targetUri)
                    }
                }
                else -> {
                    val targetUri = directUri?.takeIf { it.isNotBlank() }
                        ?: FileFormatUtils.buildVlcUri(server, relativePath)
                    libVlcBrowser.listUri(server, relativePath, targetUri)
                }
            }
            // Only cache non-empty results so a transient timeout never poisons the cache
            if (rawItems.isNotEmpty()) {
                directoryCache.put(key, rawItems)
            }
            rawItems
        }
    }

    suspend fun deleteItem(
        server: NetworkServer,
        item: NetworkFileItem
    ): Result<Unit> {
        return when (server.protocol) {
            NetworkProtocol.SMB -> {
                val res = smbBrowser.deleteItem(server, item)
                if (res.isSuccess) {
                    directoryCache.clear()
                }
                res
            }
            else -> Result.failure(UnsupportedOperationException(str(R.string.delete_only_smb)))
        }
    }

    suspend fun testConnection(server: NetworkServer): Result<String> {
        return when (server.protocol) {
            NetworkProtocol.SMB -> {
                val smbRes = smbBrowser.testConnection(server)
                if (smbRes.isSuccess) smbRes
                else runCatching {
                    val uri = FileFormatUtils.buildVlcUri(server, "")
                    libVlcBrowser.listUri(server, "", uri)
                    str(R.string.connected_via_libvlc, server.host)
                }
            }
            else -> runCatching {
                val uri = FileFormatUtils.buildVlcUri(server, "")
                libVlcBrowser.listUri(server, "", uri)
                str(R.string.connected_to, server.host)
            }
        }
    }

    fun sortAndFilter(
        items: List<NetworkFileItem>,
        sortOrder: SortOrder,
        showHidden: Boolean,
        query: String = ""
    ): List<NetworkFileItem> {
        val trimmedQuery = query.trim()
        val filtered = items.filter { item ->
            if (!showHidden && FileFormatUtils.isHiddenFile(item.name)) return@filter false
            if (!item.isDirectory && !item.isVideo) return@filter false
            if (trimmedQuery.isNotEmpty() && !item.name.contains(trimmedQuery, ignoreCase = true)) {
                return@filter false
            }
            true
        }

        val comparator = Comparator<NetworkFileItem> { a, b ->
            if (a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            when (sortOrder) {
                SortOrder.NAME_ASC -> FileFormatUtils.naturalCompare(a.name, b.name)
                SortOrder.NAME_DESC -> FileFormatUtils.naturalCompare(b.name, a.name)
                SortOrder.DATE_DESC -> b.lastModifiedMs.compareTo(a.lastModifiedMs)
                    .takeIf { it != 0 } ?: FileFormatUtils.naturalCompare(a.name, b.name)
                SortOrder.DATE_ASC -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                    .takeIf { it != 0 } ?: FileFormatUtils.naturalCompare(a.name, b.name)
                SortOrder.SIZE_DESC -> b.sizeBytes.compareTo(a.sizeBytes)
                    .takeIf { it != 0 } ?: FileFormatUtils.naturalCompare(a.name, b.name)
                SortOrder.SIZE_ASC -> a.sizeBytes.compareTo(b.sizeBytes)
                    .takeIf { it != 0 } ?: FileFormatUtils.naturalCompare(a.name, b.name)
            }
        }
        return filtered.sortedWith(comparator)
    }

    fun findSidecarSubtitles(
        server: NetworkServer,
        parentPath: String,
        videoFileName: String,
        parentDirectUri: String? = null
    ): List<NetworkFileItem> {
        val allItems = getCached(server, parentPath, parentDirectUri) ?: return emptyList()
        val videoBase = FileFormatUtils.baseNameOf(videoFileName).lowercase()
        return allItems.filter { item ->
            item.isSubtitle && FileFormatUtils.baseNameOf(item.name).lowercase().startsWith(videoBase)
        }
    }

    fun clearCache() {
        directoryCache.clear()
        smbjUnavailableHosts.clear()
    }

    fun close() {
        smbBrowser.closeAll()
        libVlcBrowser.release()
    }
}
