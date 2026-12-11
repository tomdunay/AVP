package com.avp.tv.data.network

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.util.Log
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.net.URLDecoder
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * High-speed SMB2/3 browser backed by SMBJ with pooled connections/sessions.
 * Dramatically faster than LibVLC parsing for large folders (1000+ files).
 */
class SmbBrowser {

    private val config: SmbConfig by lazy {
        SmbConfig.builder()
            .withTimeout(6, TimeUnit.SECONDS)
            .withSoTimeout(10, TimeUnit.SECONDS)
            .withReadBufferSize(64 * 1024)
            .withWriteBufferSize(64 * 1024)
            .withMultiProtocolNegotiate(true)
            .build()
    }

    private val client: SMBClient by lazy { SMBClient(config) }

    private data class PooledSession(
        val connection: Connection,
        val session: Session,
        val shares: ConcurrentHashMap<String, DiskShare> = ConcurrentHashMap()
    )

    private val sessions = ConcurrentHashMap<String, PooledSession>()

    private fun sessionKey(server: NetworkServer): String =
        "${server.host}:${server.port}:${server.domain}:${server.username}:${server.password.hashCode()}"

    private fun buildAuthContext(server: NetworkServer): AuthenticationContext {
        return if (server.username.isBlank()) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(
                server.username,
                server.password.toCharArray(),
                server.domain.ifBlank { null }
            )
        }
    }

    // Per-server locks so one slow/unreachable NAS never blocks Multi-TV sync or browsing another server
    private val serverLocks = ConcurrentHashMap<String, Any>()
    private fun lockForKey(key: String): Any = serverLocks.computeIfAbsent(key) { Any() }

    private fun getOrCreateShare(server: NetworkServer, shareName: String): DiskShare {
        val key = sessionKey(server)
        return synchronized(lockForKey(key)) {
            val existing = sessions[key]
            if (existing != null && existing.connection.isConnected) {
                val cachedShare = existing.shares[shareName]
                if (cachedShare != null && cachedShare.isConnected) {
                    return@synchronized cachedShare
                }
                try {
                    val share = existing.session.connectShare(shareName) as DiskShare
                    existing.shares[shareName] = share
                    return@synchronized share
                } catch (_: Exception) {
                    closeSessionLocked(key)
                }
            } else if (existing != null) {
                closeSessionLocked(key)
            }

            val resolvedHost = NetBiosResolver.resolveHost(server.host)
            val port = if (server.port > 0) server.port else 445
            val connection = client.connect(resolvedHost, port)
            try {
                val session = authenticateWithFallback(connection, server)
                val share = session.connectShare(shareName) as DiskShare
                val pooled = PooledSession(connection, session)
                pooled.shares[shareName] = share
                sessions.put(key, pooled)?.let { old ->
                    old.shares.values.forEach { runCatching { it.close() } }
                    runCatching { old.session.close() }
                    runCatching { old.connection.close() }
                }
                share
            } catch (t: Throwable) {
                runCatching { connection.close() }
                throw t
            }
        }
    }

    private fun authenticateWithFallback(connection: Connection, server: NetworkServer): Session {
        return if (server.username.isBlank()) {
            try {
                connection.authenticate(AuthenticationContext.guest())
            } catch (_: Exception) {
                connection.authenticate(AuthenticationContext.anonymous())
            }
        } else {
            connection.authenticate(buildAuthContext(server))
        }
    }

    private fun closeSessionLocked(key: String) {
        val pooled = sessions.remove(key) ?: return
        pooled.shares.values.forEach { runCatching { it.close() } }
        runCatching { pooled.session.close() }
        runCatching { pooled.connection.close() }
    }

    private fun closeSession(key: String) {
        synchronized(lockForKey(key)) { closeSessionLocked(key) }
    }

    /**
     * Lists files in an SMB directory.
     * [relativePath] is relative to the server's shareName (or starts with "shareName/..." if server.shareName is blank).
     */
    suspend fun listDirectory(
        server: NetworkServer,
        relativePath: String
    ): List<NetworkFileItem> = withContext(Dispatchers.IO) {
        val (shareName, dirPath) = resolveShareAndPath(server, relativePath)
        require(shareName.isNotBlank()) { "Share name is required for SMB listing" }

        val smbPath = dirPath.replace('/', '\\').trim('\\')
        val entries = try {
            val share = getOrCreateShare(server, shareName)
            share.list(smbPath)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            closeSession(sessionKey(server))
            val share = getOrCreateShare(server, shareName)
            share.list(smbPath)
        }
        val items = ArrayList<NetworkFileItem>(entries.size)

        for (info in entries) {
            val name = info.fileName ?: continue
            if (name == "." || name == "..") continue

            val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
            val childRelative = if (relativePath.isBlank()) {
                name
            } else {
                "${relativePath.trimEnd('/')}/$name"
            }

            val fullUri = FileFormatUtils.buildVlcUri(server, childRelative)
            val sizeBytes = if (isDir) 0L else info.endOfFile
            val lastModMs = runCatching { info.lastWriteTime.toEpochMillis() }.getOrDefault(0L)

            items.add(
                NetworkFileItem(
                    id = "${server.id}:$childRelative",
                    name = name,
                    path = childRelative,
                    fullUri = fullUri,
                    isDirectory = isDir,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = lastModMs,
                    protocol = NetworkProtocol.SMB,
                    serverId = server.id
                )
            )
        }
        items
    }

    suspend fun deleteItem(
        server: NetworkServer,
        item: NetworkFileItem
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val (shareName, targetPath) = resolveShareAndPathForItem(server, item)
            require(shareName.isNotBlank()) { "Cannot delete a top-level SMB share root" }
            require(targetPath.isNotBlank()) { "Cannot delete a top-level SMB share root" }
            runCatching { Log.d("AVP_SMB_DELETE", "Deleting host=${server.host} share='$shareName' path='$targetPath' isDir=${item.isDirectory}") }

            try {
                // Always use a fresh share handle if pooled connection is stale
                val share = try {
                    getOrCreateShare(server, shareName)
                } catch (_: Exception) {
                    closeSession(sessionKey(server))
                    getOrCreateShare(server, shareName)
                }

                val smbPath = targetPath.replace('/', '\\').trim('\\')
                if (item.isDirectory) {
                    if (!share.folderExists(smbPath)) {
                        throw FileNotFoundException("Folder not found: //$shareName/$targetPath")
                    }
                    deleteDirectoryRecursive(share, smbPath)
                    if (share.folderExists(smbPath)) {
                        throw IllegalStateException("Folder still exists after delete: //$shareName/$targetPath")
                    }
                } else {
                    if (!share.fileExists(smbPath)) {
                        throw FileNotFoundException("File not found: //$shareName/$targetPath")
                    }
                    share.rm(smbPath)
                    if (share.fileExists(smbPath)) {
                        throw IllegalStateException("File still exists after delete: //$shareName/$targetPath")
                    }
                }
                runCatching { Log.d("AVP_SMB_DELETE", "Deleted via SMBJ: //$shareName/$targetPath") }
            } catch (smbjError: Throwable) {
                if (smbjError is CancellationException) throw smbjError
                closeSession(sessionKey(server))
                runCatching { Log.w("AVP_SMB_DELETE", "SMBJ delete failed (${smbjError.message}), falling back to jCIFS") }
                JcifsFallbackClient.deleteItem(
                    server = server,
                    shareName = shareName,
                    targetPath = targetPath,
                    isDirectory = item.isDirectory
                )
                runCatching { Log.d("AVP_SMB_DELETE", "Deleted via jCIFS: //$shareName/$targetPath") }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Resolves (shareName, relativePathInsideShare) reliably even when a folder was opened
     * via a Favorite or Direct URI (where item.path may omit the leading share name),
     * and handles special characters (#, ?, +, spaces) without Uri.parse truncation.
     */
    fun resolveShareAndPathForItem(server: NetworkServer, item: NetworkFileItem): Pair<String, String> {
        if (item.fullUri.startsWith("smb://", ignoreCase = true)) {
            val withoutScheme = item.fullUri.substring(6) // strip "smb://"
            val firstSlash = withoutScheme.indexOf('/')
            if (firstSlash > 0 && firstSlash < withoutScheme.lastIndex) {
                val rawPath = withoutScheme.substring(firstSlash + 1).trim('/', '\\')
                val decodedPath = runCatching {
                    // Protect literal '+' before URLDecoder.decode (which turns '+' into space)
                    URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
                }.getOrDefault(rawPath).trim('/', '\\')

                val shareSlash = decodedPath.indexOf('/')
                if (shareSlash > 0) {
                    val uriShare = decodedPath.substring(0, shareSlash)
                    val uriTarget = decodedPath.substring(shareSlash + 1).trim('/', '\\')
                    if (uriShare.isNotBlank() && uriTarget.isNotBlank()) {
                        return uriShare to uriTarget
                    }
                }
            }
        }
        return resolveShareAndPath(server, item.path)
    }

    private fun deleteDirectoryRecursive(share: DiskShare, smbDirPath: String) {
        val entries = share.list(smbDirPath)
        for (entry in entries) {
            val name = entry.fileName ?: continue
            if (name == "." || name == "..") continue
            val childPath = if (smbDirPath.isBlank()) name else "$smbDirPath\\$name"
            val isDir = (entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
            if (isDir) {
                deleteDirectoryRecursive(share, childPath)
            } else {
                share.rm(childPath)
            }
        }
        share.rmdir(smbDirPath, false)
    }

    suspend fun testConnection(server: NetworkServer): Result<String> = withContext(Dispatchers.IO) {
        try {
            val resolvedHost = NetBiosResolver.resolveHost(server.host)
            val port = if (server.port > 0) server.port else 445
            val (topShare, _) = resolveShareAndPath(server, "")
            val msg = client.connect(resolvedHost, port).use { conn ->
                authenticateWithFallback(conn, server).use { session ->
                    if (topShare.isNotBlank()) {
                        (session.connectShare(topShare) as DiskShare).use { share ->
                            share.list("")
                        }
                        str(R.string.connected_to, "//${resolvedHost}/${topShare}")
                    } else {
                        str(R.string.authenticated_with, resolvedHost)
                    }
                }
            }
            Result.success(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun resolveShareAndPath(server: NetworkServer, relativePath: String): Pair<String, String> {
        val cleanedRel = relativePath.replace('\\', '/').trim('/')
        val cleanedShare = server.shareName.replace('\\', '/').trim('/')
        val combined = when {
            cleanedShare.isBlank() -> cleanedRel
            cleanedRel.isBlank() -> cleanedShare
            else -> "$cleanedShare/$cleanedRel"
        }
        val firstSlash = combined.indexOf('/')
        return if (firstSlash < 0) {
            combined to ""
        } else {
            combined.substring(0, firstSlash) to combined.substring(firstSlash + 1)
        }
    }

    suspend fun readTextFile(
        server: NetworkServer,
        relativePath: String
    ): Result<String?> = withContext(Dispatchers.IO) {
        try {
            val (shareName, filePath) = resolveShareAndPath(server, relativePath)
            require(shareName.isNotBlank()) { "Share name is required to read sync file (set Sync Folder to <ShareName>/...)" }
            require(filePath.isNotBlank()) { "File path is required" }

            val text = try {
                val share = try {
                    getOrCreateShare(server, shareName)
                } catch (_: Exception) {
                    closeSession(sessionKey(server))
                    getOrCreateShare(server, shareName)
                }

                val smbPath = filePath.replace('/', '\\').trim('\\')
                if (!share.fileExists(smbPath)) {
                    null
                } else {
                    share.openFile(
                        smbPath,
                        EnumSet.of(AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null
                    ).use { file ->
                        file.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                closeSession(sessionKey(server))
                JcifsFallbackClient.readTextFile(server, shareName, filePath)
            }
            Result.success(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun writeTextFile(
        server: NetworkServer,
        relativePath: String,
        content: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val (shareName, filePath) = resolveShareAndPath(server, relativePath)
            require(shareName.isNotBlank()) { "Share name is required to write sync file (set Sync Folder to <ShareName>/...)" }
            require(filePath.isNotBlank()) { "File path is required" }

            try {
                val share = try {
                    getOrCreateShare(server, shareName)
                } catch (_: Exception) {
                    closeSession(sessionKey(server))
                    getOrCreateShare(server, shareName)
                }

                val smbPath = filePath.replace('/', '\\').trim('\\')
                val bytes = content.toByteArray(Charsets.UTF_8)
                try {
                    // Write a temp file, then rename it over the target, so an interrupted write
                    // can never leave a truncated sync file behind.
                    share.openFile(
                        "$smbPath.tmp",
                        EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE),
                        EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OVERWRITE_IF,
                        null
                    ).use { file ->
                        file.write(bytes, 0L)
                        file.flush()
                        file.rename(smbPath, true)
                    }
                } catch (atomicErr: Exception) {
                    // Some routers/NAS do not support rename-with-replace: fall back to overwriting in place
                    Log.w("AVP_SMB_WRITE", "Atomic write failed (${atomicErr.message}), overwriting in place")
                    runCatching { share.rm("$smbPath.tmp") }
                    share.openFile(
                        smbPath,
                        EnumSet.of(AccessMask.GENERIC_WRITE),
                        EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OVERWRITE_IF,
                        null
                    ).use { file ->
                        file.write(bytes, 0L)
                        file.flush()
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                closeSession(sessionKey(server))
                JcifsFallbackClient.writeTextFile(server, shareName, filePath, content)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun closeAll() {
        for (key in sessions.keys.toList()) {
            closeSession(key)
        }
    }
}
