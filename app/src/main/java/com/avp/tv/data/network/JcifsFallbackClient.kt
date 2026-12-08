package com.avp.tv.data.network

import android.util.Log
import com.avp.tv.data.model.NetworkServer
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import java.io.FileNotFoundException
import java.util.Properties

private const val JCIFS_TAG = "AVP_JCIFS"

/**
 * Pure-Java jCIFS-ng SMB1/SMB2/SMB3 fallback client.
 * IMPORTANT: jcifs.smb.SmbFile takes RAW (unencoded) filenames — do NOT percent-encode
 * spaces as %20, or SmbFile will look for literal "%20" characters on the share!
 */
object JcifsFallbackClient {

    private fun createContext(server: NetworkServer, smb1Only: Boolean, useGuest: Boolean): CIFSContext {
        val props = Properties().apply {
            if (smb1Only) {
                setProperty("jcifs.smb.client.minVersion", "SMB1")
                setProperty("jcifs.smb.client.maxVersion", "SMB1")
                setProperty("jcifs.smb.client.enableSMB2", "false")
                setProperty("jcifs.smb.client.useSMB2Negotiation", "false")
            } else {
                setProperty("jcifs.smb.client.minVersion", "SMB202")
                setProperty("jcifs.smb.client.maxVersion", "SMB311")
                setProperty("jcifs.smb.client.enableSMB2", "true")
                setProperty("jcifs.smb.client.useSMB2Negotiation", "true")
            }
            setProperty("jcifs.smb.client.connTimeout", "5000")
            setProperty("jcifs.smb.client.responseTimeout", "8000")
            setProperty("jcifs.smb.client.soTimeout", "8000")
            setProperty("jcifs.smb.client.dfs.disabled", "true")
            setProperty("jcifs.smb.client.allowGuestFallback", "true")
            setProperty("jcifs.resolveOrder", "DNS")
        }
        val base = BaseContext(PropertyConfiguration(props))
        return when {
            server.username.isNotBlank() -> {
                base.withCredentials(
                    NtlmPasswordAuthenticator(
                        server.domain.ifBlank { null },
                        server.username,
                        server.password
                    )
                )
            }
            useGuest -> base.withGuestCrendentials()
            else -> base.withAnonymousCredentials()
        }
    }

    private fun buildSmbUrl(resolvedHost: String, port: Int, shareName: String, relativePath: String, isDir: Boolean): String {
        val hostPart = if (port > 0 && port != 445) "$resolvedHost:$port" else resolvedHost
        val cleanShare = shareName.trim('/', '\\')
        val cleanPath = relativePath.replace('\\', '/').trim('/')
        val base = if (cleanPath.isBlank()) {
            "smb://$hostPart/$cleanShare/"
        } else {
            "smb://$hostPart/$cleanShare/$cleanPath"
        }
        return if (isDir && !base.endsWith("/")) "$base/" else base
    }

    private inline fun <T> executeWithFallback(
        server: NetworkServer,
        actionName: String,
        block: (CIFSContext, String) -> T
    ): T {
        val resolvedHost = NetBiosResolver.resolveHost(server.host)
        val attempts = if (server.username.isNotBlank()) {
            listOf(
                Pair(false, false), // SMB1..311 with user creds
                Pair(true, false)   // Strict SMB1 with user creds
            )
        } else {
            listOf(
                Pair(false, true),  // SMB1..311 guest (works on modern routers & READYSHARE SMB2/3)
                Pair(false, false), // SMB1..311 anonymous
                Pair(true, true),   // Strict SMB1 guest
                Pair(true, false)   // Strict SMB1 anonymous
            )
        }

        var lastError: Throwable? = null
        for ((smb1Only, useGuest) in attempts) {
            var ctx: CIFSContext? = null
            try {
                ctx = createContext(server, smb1Only = smb1Only, useGuest = useGuest)
                return block(ctx, resolvedHost)
            } catch (t: Throwable) {
                lastError = t
                runCatching { Log.w(JCIFS_TAG, "$actionName attempt (smb1Only=$smb1Only, guest=$useGuest) failed: ${t.message}") }
            } finally {
                runCatching { ctx?.close() }
            }
        }
        throw lastError ?: IllegalStateException("$actionName failed via jCIFS")
    }

    fun deleteItem(
        server: NetworkServer,
        shareName: String,
        targetPath: String,
        isDirectory: Boolean
    ) {
        executeWithFallback(server, "delete") { ctx, resolvedHost ->
            val url = buildSmbUrl(resolvedHost, server.port, shareName, targetPath, isDir = isDirectory)
            runCatching { Log.d(JCIFS_TAG, "Deleting via jCIFS: $url") }
            SmbFile(url, ctx).use { file ->
                if (!file.exists()) {
                    throw FileNotFoundException("Target does not exist on share: $url")
                }
                if (file.isDirectory) {
                    deleteRecursive(file)
                } else {
                    file.delete()
                }
                if (file.exists()) {
                    throw IllegalStateException("File still exists on share after delete: $url")
                }
            }
        }
    }

    private fun deleteRecursive(dir: SmbFile) {
        val children = dir.listFiles() ?: emptyArray()
        for (child in children) {
            child.use { c ->
                if (c.isDirectory) {
                    deleteRecursive(c)
                } else {
                    c.delete()
                }
            }
        }
        dir.delete()
    }

    fun readTextFile(
        server: NetworkServer,
        shareName: String,
        filePath: String
    ): String? {
        return executeWithFallback(server, "readTextFile") { ctx, resolvedHost ->
            val url = buildSmbUrl(resolvedHost, server.port, shareName, filePath, isDir = false)
            SmbFile(url, ctx).use { file ->
                if (!file.exists()) return@use null
                file.openInputStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }
    }

    fun writeTextFile(
        server: NetworkServer,
        shareName: String,
        filePath: String,
        content: String
    ) {
        executeWithFallback(server, "writeTextFile") { ctx, resolvedHost ->
            val url = buildSmbUrl(resolvedHost, server.port, shareName, filePath, isDir = false)
            runCatching { Log.d(JCIFS_TAG, "Writing via jCIFS: $url") }
            val bytes = content.toByteArray(Charsets.UTF_8)
            SmbFile(url, ctx).use { target ->
                SmbFile("$url.tmp", ctx).use { tmp ->
                    // Write a temp file first so the existing sync file stays intact if the write is cut off
                    tmp.openOutputStream().use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                    val renamed = runCatching {
                        if (target.exists()) target.delete()
                        tmp.renameTo(target)
                    }.isSuccess
                    if (!renamed) {
                        Log.w(JCIFS_TAG, "Rename of temp sync file failed, overwriting in place")
                        target.openOutputStream().use { out ->
                            out.write(bytes)
                            out.flush()
                        }
                        runCatching { tmp.delete() }
                    }
                }
            }
        }
    }
}
