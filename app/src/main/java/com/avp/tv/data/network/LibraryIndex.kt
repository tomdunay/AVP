package com.avp.tv.data.network

import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** A video or folder found on a saved server. */
data class IndexedFile(
    val name: String,
    val path: String,
    val uri: String,
    val isDirectory: Boolean,
    val serverId: Long,
    val parentPath: String
)

/**
 * The names of everything on the saved servers, so search does not have to open each folder.
 * One file per server. Addresses can contain a login, so [dir] must be private and left out of backups.
 */
class LibraryIndex(
    private val dir: File,
    private val list: suspend (NetworkServer, String, String?) -> List<NetworkFileItem>
) {
    private fun file(serverId: Long) = File(dir, "$serverId.tsv")

    fun isStale(serverId: Long, now: Long = System.currentTimeMillis()) =
        now - file(serverId).lastModified() !in 0 until MAX_AGE_MS

    fun forget(serverId: Long) {
        file(serverId).delete()
    }

    suspend fun load(server: NetworkServer): List<IndexedFile> = withContext(Dispatchers.IO) {
        runCatching {
            file(server.id).useLines { lines ->
                lines.mapNotNull { line ->
                    val part = line.split('\t')
                    if (part.size == 5) IndexedFile(part[1], part[2], part[3], part[0] == "D", server.id, part[4]) else null
                }.toList()
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Walks the server folder by folder. [beforeFolder] can hold the walk back; [onProgress] gets what
     * was found so far. Throws when the server itself cannot be opened; unreadable subfolders are skipped.
     */
    suspend fun scan(
        server: NetworkServer,
        beforeFolder: suspend () -> Unit = {},
        onProgress: suspend (List<IndexedFile>, Int) -> Unit = { _, _ -> }
    ): List<IndexedFile> = withContext(Dispatchers.IO) {
        class Folder(val path: String, val uri: String?, val depth: Int)
        val found = ArrayList<IndexedFile>()
        val seen = HashSet<String>()
        val queue = ArrayDeque(listOf(Folder("", null, 0)))
        var folders = 0
        while (queue.isNotEmpty() && folders < MAX_FOLDERS && found.size < MAX_FILES) {
            currentCoroutineContext().ensureActive()
            beforeFolder()
            val folder = queue.removeFirst()
            val items = try {
                list(server, folder.path, folder.uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (folder.depth == 0) throw e
                emptyList()
            }
            folders++
            for (item in items) {
                if (item.name.isBlank() || item.name[0] in SKIPPED || !(item.isDirectory || item.isVideo)) continue
                if (!seen.add(item.fullUri.trimEnd('/'))) continue
                val path = item.path.trim('/')
                found += IndexedFile(item.name, path, item.fullUri, item.isDirectory, server.id, folder.path)
                if (item.isDirectory && folder.depth < MAX_DEPTH) queue += Folder(path, item.fullUri, folder.depth + 1)
            }
            if (folders % 20 == 0) onProgress(found.toList(), folders)
        }
        save(server.id, found)
        found
    }

    private fun save(serverId: Long, files: List<IndexedFile>) {
        dir.mkdirs()
        val temp = File(dir, "$serverId.tmp")
        temp.bufferedWriter().use { out ->
            for (f in files) {
                val row = listOf(if (f.isDirectory) "D" else "F", f.name, f.path, f.uri, f.parentPath)
                // A tab or line break in a name cannot be stored in this format, and is vanishingly rare.
                if (row.any { '\t' in it || '\n' in it }) continue
                out.append(row.joinToString("\t")).append('\n')
            }
        }
        if (!temp.renameTo(file(serverId))) temp.delete()
    }

    companion object {
        private const val MAX_AGE_MS = 24L * 60 * 60 * 1000
        private const val MAX_FOLDERS = 4000
        private const val MAX_FILES = 40_000
        private const val MAX_DEPTH = 8

        /** Hidden, system and recycle folders: .Trash, $RECYCLE.BIN, @eaDir, #recycle. */
        private const val SKIPPED = ".$@#"
    }
}

/** Files whose cleaned-up name has every word of [query]; names starting with it come first. */
internal fun findFiles(files: List<Pair<String, IndexedFile>>, query: String, limit: Int = 100): List<IndexedFile> {
    val words = query.split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return files.asSequence().filter { (name, _) -> words.all { it in name } }
        .sortedWith(compareBy({ !it.first.startsWith(query) }, { !it.second.isDirectory }, { it.first }))
        .take(limit).map { it.second }.toList()
}
