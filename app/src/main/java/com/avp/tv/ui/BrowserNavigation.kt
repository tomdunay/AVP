package com.avp.tv.ui

import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import java.net.URI

// Older favorites can have a path relative to a pinned subfolder. The SMB URI
// still contains the share and every ancestor. Keep the encoded URI for VLC
// and the decoded, server-relative path for SMBJ and future history entries.
internal fun browserStack(
    server: NetworkServer,
    path: String,
    directUri: String?
): List<BrowserStackEntry> {
    val smb = if (server.protocol == NetworkProtocol.SMB && directUri != null) {
        runCatching { URI(directUri.replace(" ", "%20")) }.getOrNull()
            ?.takeIf { it.scheme.equals("smb", true) && it.rawAuthority != null }
    } else null
    val base = server.shareName.split('/', '\\').filter(String::isNotBlank)
    val encoded = smb?.rawPath.orEmpty().split('/').filter(String::isNotEmpty)
    val decoded = encoded.map { URI("/$it").path.drop(1) }
    val useUri = smb != null && decoded.size >= base.size &&
        base.indices.all { base[it].equals(decoded[it], ignoreCase = true) } &&
        decoded.none { it == "." || it == ".." || '/' in it || '\\' in it }
    val parts = if (useUri) decoded.drop(base.size) else path.split('/').filter(String::isNotBlank)
    return (0..parts.size).map { depth ->
        val uri = when {
            depth == parts.size -> directUri
            useUri -> "smb://${smb!!.rawAuthority}/" + encoded.take(base.size + depth).joinToString("/")
            else -> null
        }
        BrowserStackEntry(
            label = parts.getOrNull(depth - 1) ?: server.name,
            path = parts.take(depth).joinToString("/"),
            directUri = uri
        )
    }
}
