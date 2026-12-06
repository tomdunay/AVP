package com.avp.tv.player

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.EnumSet
import java.util.concurrent.TimeUnit

private const val THUMB_TAG = "AVP_THUMB"

/**
 * Provides non-blocking, cached video frame thumbnails during scrubbing.
 * Uses Android's MediaMetadataRetriever with random-access SMBJ MediaDataSource for SMB2/3
 * and native HTTP range requests for HTTP/HTTPS streams.
 * Falls back gracefully (returns null) for unsupported codecs/protocols without ever blocking UI.
 */
class SeekThumbnailProvider(
    private val uriString: String,
    private val server: NetworkServer?,
    private val relativePath: String
) {
    private val cache = LruCache<Long, ImageBitmap>(64)
    private val mutex = Mutex()

    private var retriever: MediaMetadataRetriever? = null
    private var smbDataSource: SmbMediaDataSource? = null
    private var initAttempted = false
    private var isAvailable = false
    @Volatile
    private var released = false

    fun getCachedThumbnail(positionMs: Long): ImageBitmap? {
        val bucket = bucketFor(positionMs)
        return cache.get(bucket)
    }

    suspend fun loadThumbnail(positionMs: Long): ImageBitmap? {
        if (released) return null
        val bucket = bucketFor(positionMs)
        cache.get(bucket)?.let { return it }

        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (released) return@withLock null
                cache.get(bucket)?.let { return@withLock it }

                if (!initAttempted) {
                    initAttempted = true
                    isAvailable = initializeRetriever()
                }
                if (!isAvailable || released) return@withLock null

                val r = retriever ?: return@withLock null
                val timeUs = bucket * 1000L
                val bmp: Bitmap? = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        r.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            320,
                            180
                        )
                    } else {
                        r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                }.onFailure {
                    Log.d(THUMB_TAG, "Frame fetch failed at ${bucket}ms: ${it.message}")
                }.getOrNull()

                if (bmp != null) {
                    val img = bmp.asImageBitmap()
                    cache.put(bucket, img)
                    img
                } else {
                    null
                }
            }
        }
    }

    private fun bucketFor(positionMs: Long): Long {
        val clamped = positionMs.coerceAtLeast(0L)
        return (clamped / 5000L) * 5000L
    }

    private fun initializeRetriever(): Boolean {
        return runCatching {
            val r = MediaMetadataRetriever()
            when {
                uriString.startsWith("http://", ignoreCase = true) ||
                    uriString.startsWith("https://", ignoreCase = true) -> {
                    r.setDataSource(uriString, emptyMap())
                    retriever = r
                    true
                }

                server != null && server.protocol == NetworkProtocol.SMB && relativePath.isNotBlank() -> {
                    val ds = SmbMediaDataSource.open(server, relativePath) ?: return false
                    smbDataSource = ds
                    r.setDataSource(ds)
                    retriever = r
                    true
                }

                else -> {
                    r.release()
                    false
                }
            }
        }.onFailure {
            Log.d(THUMB_TAG, "Thumbnail retriever unavailable for $uriString: ${it.message}")
            runCatching { retriever?.release() }
            retriever = null
            runCatching { smbDataSource?.close() }
            smbDataSource = null
        }.getOrDefault(false)
    }

    fun release() {
        released = true
        runCatching { retriever?.release() }
        retriever = null
        runCatching { smbDataSource?.close() }
        smbDataSource = null
        cache.evictAll()
    }
}

/**
 * Random-access Android MediaDataSource backed by an SMBJ read-only file handle.
 * Allows MediaMetadataRetriever to fetch keyframes directly over SMB2/3 without downloading the file.
 */
private class SmbMediaDataSource private constructor(
    private val client: SMBClient,
    private val connection: Connection,
    private val session: Session,
    private val share: DiskShare,
    private val file: SmbFile,
    private val fileSize: Long
) : MediaDataSource() {

    override fun getSize(): Long = fileSize

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= fileSize) return -1
        val toRead = minOf(size.toLong(), fileSize - position).toInt()
        if (toRead <= 0) return 0
        return runCatching {
            file.read(buffer, position, offset, toRead)
        }.getOrDefault(-1)
    }

    @Synchronized
    override fun close() {
        runCatching { file.close() }
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }

    companion object {
        fun open(server: NetworkServer, relativePath: String): SmbMediaDataSource? {
            val cleaned = relativePath.trim('/', '\\')
            val (shareName, filePath) = if (server.shareName.isNotBlank()) {
                server.shareName.trim('/', '\\') to cleaned
            } else {
                val idx = cleaned.indexOf('/')
                if (idx < 0) return null
                cleaned.substring(0, idx) to cleaned.substring(idx + 1)
            }
            if (shareName.isBlank() || filePath.isBlank()) return null

            val config = SmbConfig.builder()
                .withTimeout(5, TimeUnit.SECONDS)
                .withSoTimeout(8, TimeUnit.SECONDS)
                .withMultiProtocolNegotiate(true)
                .build()
            val client = SMBClient(config)
            return try {
                val host = server.host.trim().removePrefix("smb://").trimEnd('/')
                val port = if (server.port > 0) server.port else 445
                val conn = client.connect(host, port)
                val auth = if (server.username.isBlank()) {
                    AuthenticationContext.anonymous()
                } else {
                    AuthenticationContext(
                        server.username,
                        server.password.toCharArray(),
                        server.domain.ifBlank { null }
                    )
                }
                val sess = conn.authenticate(auth)
                val share = sess.connectShare(shareName) as DiskShare
                val smbPath = filePath.replace('/', '\\')
                val file = share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null
                )
                val size = file.fileInformation.standardInformation.endOfFile
                SmbMediaDataSource(client, conn, sess, share, file, size)
            } catch (e: Exception) {
                runCatching { client.close() }
                Log.d(THUMB_TAG, "SmbMediaDataSource open failed: ${e.message}")
                null
            }
        }
    }
}
