package com.avp.tv.data.network

import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * High-speed SMB2/3 browser backed by SMBJ with pooled connections/sessions.
 * Dramatically faster than LibVLC parsing for large folders (1000+ files).
 */
class SmbBrowser {

    private val config: SmbConfig = SmbConfig.builder()
        .withTimeout(3, TimeUnit.SECONDS)
        .withSoTimeout(6, TimeUnit.SECONDS)
        .withMultiProtocolNegotiate(true)
        .build()

    private val client = SMBClient(config)

    private data class PooledSession(
        val connection: Connection,
        val session: Session,
        val shares: ConcurrentHashMap<String, DiskShare> = ConcurrentHashMap()
    )

    private val sessions = ConcurrentHashMap<String, PooledSession>()

    private fun sessionKey(server: NetworkServer): String =
        "${server.host}:${server.port}:${server.domain}:${server.username}"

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

    private fun getOrCreateShare(server: NetworkServer, shareName: String): DiskShare {
        val key = sessionKey(server)
        val existing = sessions[key]
        if (existing != null && existing.connection.isConnected) {
            val cachedShare = existing.shares[shareName]
            if (cachedShare != null && cachedShare.isConnected) {
                return cachedShare
            }
            try {
                val share = existing.session.connectShare(shareName) as DiskShare
                existing.shares[shareName] = share
                return share
            } catch (_: Exception) {
                closeSession(key)
            }
        } else if (existing != null) {
            closeSession(key)
        }

        val resolvedHost = NetBiosResolver.resolveHost(server.host)
        val port = if (server.port > 0) server.port else 445
        val connection = client.connect(resolvedHost, port)
        val session = authenticateWithFallback(connection, server)
        val share = session.connectShare(shareName) as DiskShare
        val pooled = PooledSession(connection, session)
        pooled.shares[shareName] = share
        sessions[key] = pooled
        return share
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

    private fun closeSession(key: String) {
        val pooled = sessions.remove(key) ?: return
        pooled.shares.values.forEach { runCatching { it.close() } }
        runCatching { pooled.session.close() }
        runCatching { pooled.connection.close() }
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

        val share = try {
            getOrCreateShare(server, shareName)
        } catch (e: Exception) {
            closeSession(sessionKey(server))
            getOrCreateShare(server, shareName)
        }

        val smbPath = dirPath.replace('/', '\\').trim('\\')
        val entries = share.list(smbPath)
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
        runCatching {
            val (shareName, targetPath) = resolveShareAndPath(server, item.path)
            require(shareName.isNotBlank()) { "Cannot delete a top-level SMB share root" }
            require(targetPath.isNotBlank()) { "Cannot delete a top-level SMB share root" }

            val share = try {
                getOrCreateShare(server, shareName)
            } catch (_: Exception) {
                closeSession(sessionKey(server))
                getOrCreateShare(server, shareName)
            }

            val smbPath = targetPath.replace('/', '\\').trim('\\')
            if (item.isDirectory) {
                deleteDirectoryRecursive(share, smbPath)
            } else {
                share.rm(smbPath)
            }
        }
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
        runCatching {
            val resolvedHost = NetBiosResolver.resolveHost(server.host)
            val port = if (server.port > 0) server.port else 445
            client.connect(resolvedHost, port).use { conn ->
                authenticateWithFallback(conn, server).use { session ->
                    if (server.shareName.isNotBlank()) {
                        (session.connectShare(server.shareName) as DiskShare).use { share ->
                            share.list("")
                        }
                        "Connected to //${resolvedHost}/${server.shareName}"
                    } else {
                        "Authenticated with $resolvedHost"
                    }
                }
            }
        }
    }

    fun resolveShareAndPath(server: NetworkServer, relativePath: String): Pair<String, String> {
        val cleaned = relativePath.trim('/', '\\')
        if (server.shareName.isNotBlank()) {
            return server.shareName.trim('/', '\\') to cleaned
        }
        val firstSlash = cleaned.indexOf('/')
        return if (firstSlash < 0) {
            cleaned to ""
        } else {
            cleaned.substring(0, firstSlash) to cleaned.substring(firstSlash + 1)
        }
    }

    fun closeAll() {
        sessions.keys.toList().forEach { closeSession(it) }
    }
}
