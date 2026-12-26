package com.avp.tv.data.network

import android.util.Log
import com.avp.tv.R
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.i18n.str
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.server.Server
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** The server answered, and has nothing to show this user. */
internal class NoSharedFoldersException(message: String) : IOException(message)

private const val SIGNING_REQUIRED = 0x02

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
    ) {
        fun closeQuietly() {
            shares.values.forEach { runCatching { it.close() } }
            runCatching { session.close() }
            runCatching { connection.close() }
        }
    }

    private val sessions = ConcurrentHashMap<String, PooledSession>()

    private fun sessionKey(server: NetworkServer): String =
        "${server.host}:${server.port}:${server.domain}:${server.username}:${server.password.hashCode()}"

    private fun String.toSmbPath(): String = replace('/', '\\').trim('\\')

    private fun getFreshShare(server: NetworkServer, shareName: String): DiskShare = try {
        getOrCreateShare(server, shareName)
    } catch (_: Exception) {
        closeSession(sessionKey(server))
        getOrCreateShare(server, shareName)
    }

    private suspend fun <T> withSmbFallback(
        server: NetworkServer,
        smbjBlock: () -> T,
        jcifsFallback: (Throwable) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        try {
            val value = try {
                smbjBlock()
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                closeSession(sessionKey(server))
                jcifsFallback(err)
            }
            Result.success(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    // Per-server locks so one slow/unreachable NAS never blocks browsing another server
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
                sessions.put(key, pooled)?.closeQuietly()
                share
            } catch (t: Throwable) {
                runCatching { connection.close() }
                throw t
            }
        }
    }

    private fun authenticateWithFallback(connection: Connection, server: NetworkServer): Session {
        return if (isGuest(server)) {
            try {
                allowUnsignedGuest(connection)
                connection.authenticate(AuthenticationContext.guest())
            } catch (_: Exception) {
                connection.authenticate(AuthenticationContext.anonymous())
            }
        } else {
            connection.authenticate(
                AuthenticationContext(server.username, server.password.toCharArray(), server.domain.ifBlank { null })
            )
        }
    }

    /** Without a password there is nothing to log in with but guest access. */
    private fun isGuest(server: NetworkServer) = server.username.isBlank() ||
        (server.username.equals("guest", ignoreCase = true) && server.password.isEmpty())

    /**
     * macOS asks for signed messages and still lets guests in without them, as a guest has no key to sign with.
     * SMBJ gives up on that combination, so for guests only it does not get to see the request for signing.
     */
    private fun allowUnsignedGuest(connection: Connection) {
        val context = connection.connectionContext
        if (!context.isServerRequiresSigning) return
        val known = context.server
        context.server = Server(known.serverName, known.port).apply {
            init(known.serverGUID, known.dialectRevision, known.securityMode and SIGNING_REQUIRED.inv(), known.capabilities)
        }
    }

    /** The folders a server shares, shown when no folder was chosen for it. */
    private fun listShares(server: NetworkServer): List<NetworkFileItem> {
        val host = NetBiosResolver.resolveHost(server.host)
        val names = client.connect(host, if (server.port > 0) server.port else 445).use { connection ->
            authenticateWithFallback(connection, server).use { SmbShareList.read(it, host) }
        }
        if (names.isEmpty()) throw NoSharedFoldersException(str(if (isGuest(server)) R.string.err_no_guest_folders else R.string.err_no_shared_folders))
        return names.map { name ->
            NetworkFileItem(
                id = "${server.id}:$name",
                name = name,
                path = name,
                fullUri = FileFormatUtils.buildVlcUri(server, name),
                isDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = 0L,
                protocol = NetworkProtocol.SMB,
                serverId = server.id
            )
        }
    }

    private fun closeSessionLocked(key: String) {
        sessions.remove(key)?.closeQuietly()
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
        relativePath: String,
        reconnect: Boolean = false
    ): List<NetworkFileItem> = withContext(Dispatchers.IO) {
        if (reconnect) closeSession(sessionKey(server))
        val (shareName, dirPath) = resolveShareAndPath(server, relativePath)
        if (shareName.isBlank()) return@withContext listShares(server)

        val smbPath = dirPath.toSmbPath()
        val entries = try {
            val share = getOrCreateShare(server, shareName)
            share.list(smbPath)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            closeSession(sessionKey(server))
            try {
                getOrCreateShare(server, shareName).list(smbPath)
            } catch (retryError: Exception) {
                closeSession(sessionKey(server))
                throw retryError
            }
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
    ): Result<Unit> = withSmbFallback(
        server = server,
        smbjBlock = {
            val (shareName, targetPath) = resolveShareAndPathForItem(server, item)
            require(shareName.isNotBlank() && targetPath.isNotBlank()) { "Cannot delete a top-level SMB share root" }
            runCatching { Log.d("AVP_SMB_DELETE", "Deleting host=${server.host} share='$shareName' path='$targetPath' isDir=${item.isDirectory}") }
            val share = getFreshShare(server, shareName)
            val smbPath = targetPath.toSmbPath()
            if (item.isDirectory) {
                if (!share.folderExists(smbPath)) throw FileNotFoundException("Folder not found: //$shareName/$targetPath")
                deleteDirectoryRecursive(share, smbPath)
                if (share.folderExists(smbPath)) throw IllegalStateException("Folder still exists after delete: //$shareName/$targetPath")
            } else {
                if (!share.fileExists(smbPath)) throw FileNotFoundException("File not found: //$shareName/$targetPath")
                share.rm(smbPath)
                if (share.fileExists(smbPath)) throw IllegalStateException("File still exists after delete: //$shareName/$targetPath")
            }
            runCatching { Log.d("AVP_SMB_DELETE", "Deleted via SMBJ: //$shareName/$targetPath") }
        },
        jcifsFallback = { smbjError ->
            val (shareName, targetPath) = resolveShareAndPathForItem(server, item)
            require(shareName.isNotBlank() && targetPath.isNotBlank()) { "Cannot delete a top-level SMB share root" }
            runCatching { Log.w("AVP_SMB_DELETE", "SMBJ delete failed (${smbjError.message}), falling back to jCIFS") }
            JcifsFallbackClient.deleteItem(server, shareName, targetPath, item.isDirectory)
            runCatching { Log.d("AVP_SMB_DELETE", "Deleted via jCIFS: //$shareName/$targetPath") }
        }
    )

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
                    } else if (SmbShareList.read(session, resolvedHost).isEmpty()) {
                        throw NoSharedFoldersException(str(if (isGuest(server)) R.string.err_no_guest_folders else R.string.err_no_shared_folders))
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

    fun closeAll() {
        for (key in sessions.keys.toList()) {
            closeSession(key)
        }
    }
}
