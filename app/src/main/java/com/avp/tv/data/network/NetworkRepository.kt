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
    // with a TTL so subsequent folder clicks skip SMBJ immediately without permanently downgrading
    // healthy hosts on transient Wi-Fi glitches or per-folder access errors.
    private val smbjUnavailableHosts = ConcurrentHashMap<String, Long>()
    private val smbjUnavailableTtlMs = 5L * 60L * 1000L

    private fun isSmbjUnavailable(hostKey: String): Boolean {
        val failedAt = smbjUnavailableHosts[hostKey] ?: return false
        if (System.currentTimeMillis() - failedAt > smbjUnavailableTtlMs) {
            smbjUnavailableHosts.remove(hostKey, failedAt)
            return false
        }
        return true
    }

    private fun isFolderOrAuthSmbError(err: Throwable): Boolean {
        val msg = generateSequence(err) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
        return msg.contains("STATUS_ACCESS_DENIED", ignoreCase = true) ||
            msg.contains("STATUS_OBJECT_NAME_NOT_FOUND", ignoreCase = true) ||
            msg.contains("STATUS_OBJECT_PATH_NOT_FOUND", ignoreCase = true) ||
            msg.contains("STATUS_LOGON_FAILURE", ignoreCase = true)
    }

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

        return try {
            val rawItems = when (server.protocol) {
                NetworkProtocol.SMB -> {
                    val hostKey = "${server.host.trim().lowercase()}:${server.port}"
                    val (shareName, _) = smbBrowser.resolveShareAndPath(server, relativePath)
                    if (shareName.isNotBlank() && !isSmbjUnavailable(hostKey)) {
                        try {
                            smbBrowser.listDirectory(server, relativePath)
                        } catch (smbErr: Throwable) {
                            if (smbErr is CancellationException) throw smbErr
                            if (!isFolderOrAuthSmbError(smbErr)) {
                                Log.w(REPO_TAG, "SMBJ failed for $hostKey (${smbErr.message}), remembering LibVLC-only")
                                smbjUnavailableHosts[hostKey] = System.currentTimeMillis()
                            } else {
                                Log.w(REPO_TAG, "SMBJ folder/auth error for $hostKey (${smbErr.message}), trying LibVLC fallback")
                            }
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
            Result.success(rawItems)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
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
                    // Only invalidate cache entries for this server instead of wiping all 128 cached folders
                    val serverPrefix = "${server.id}:"
                    val uriPrefix = "uri:${server.id}:"
                    directoryCache.invalidateWhere { key ->
                        key.startsWith(serverPrefix) || key.startsWith(uriPrefix)
                    }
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
                else try {
                    val uri = FileFormatUtils.buildVlcUri(server, "")
                    libVlcBrowser.listUri(server, "", uri, throwOnFailure = true)
                    Result.success(str(R.string.connected_via_libvlc, server.host))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }
            else -> try {
                val uri = FileFormatUtils.buildVlcUri(server, "")
                libVlcBrowser.listUri(server, "", uri, throwOnFailure = true)
                Result.success(str(R.string.connected_to, server.host))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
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
        val subtitles = getCachedEntry(server, parentPath, parentDirectUri)?.subtitles ?: return emptyList()
        if (subtitles.isEmpty()) return emptyList()
        val videoBase = FileFormatUtils.baseNameOf(videoFileName)
        return subtitles.filter { item ->
            item.name.startsWith(videoBase, ignoreCase = true) &&
                FileFormatUtils.baseNameOf(item.name).startsWith(videoBase, ignoreCase = true)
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
