package com.avp.tv.data.iptv

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, zero-dependency IPTV channel logo loader with:
 * - In-memory LRU cache bounded by bytes (1/32 of the app heap, 4-12 MB), trimmed on low memory
 * - 7-day disk cache in cacheDir/iptv_logos
 * - Bounded concurrency (6 parallel downloads) at background thread priority
 * - Negative cache so broken logo URLs are never retried during a session
 */
object ChannelLogoCache {

    private const val MAX_DIM_PX = 128
    private const val DISK_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_DISK_CACHE_BYTES = 40L * 1024L * 1024L
    private val diskPrunedOnce = AtomicBoolean(false)

    private val memoryCacheBytes: Int = (Runtime.getRuntime().maxMemory() / 32L)
        .coerceIn(4L * 1024 * 1024, 12L * 1024 * 1024).toInt()

    // Sized by bytes, not count: one 256x256 ARGB logo is 256 KB, so a count of 180 could reach ~46 MB.
    private val memoryCache = object : LruCache<String, ImageBitmap>(memoryCacheBytes) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * (if (value.config == ImageBitmapConfig.Argb8888) 4 else 2))
                .coerceAtLeast(1)
    }

    /** Called from Application.onTrimMemory: drop logos (they reload from the disk cache). */
    @Suppress("DEPRECATION") // still sent by the Android versions AVP supports
    fun trimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            memoryCache.evictAll()
            failedUrls.clear()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            memoryCache.trimToSize(memoryCacheBytes / 2)
        }
    }
    private val failedUrls = ConcurrentHashMap.newKeySet<String>()
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    // Fixed striped mutexes avoid check-then-act removal races and unbounded map growth
    private val urlStripes = Array(64) { Mutex() }
    private val downloadSemaphore = Semaphore(permits = 6)

    private fun markFailed(url: String) {
        if (failedUrls.size > 2000) failedUrls.clear()
        failedUrls.add(url)
    }

    private fun lockForUrl(url: String): Mutex =
        urlStripes[(url.hashCode() and 0x7FFFFFFF) % urlStripes.size]

    private fun pruneDiskCacheAsync(cacheDir: File) {
        if (!diskPrunedOnce.compareAndSet(false, true)) return
        Thread {
            runCatching {
                val files = cacheDir.listFiles() ?: return@runCatching
                val now = System.currentTimeMillis()
                val survivors = ArrayList<File>(files.size)
                var totalBytes = 0L
                for (f in files) {
                    if (f.name.endsWith(".tmp") || (now - f.lastModified()) > DISK_TTL_MS) {
                        f.delete()
                    } else {
                        survivors.add(f)
                        totalBytes += f.length()
                    }
                }
                if (totalBytes > MAX_DISK_CACHE_BYTES) {
                    survivors.sortBy { it.lastModified() }
                    for (f in survivors) {
                        if (totalBytes <= (MAX_DISK_CACHE_BYTES * 3L) / 4L) break
                        val len = f.length()
                        if (f.delete()) totalBytes -= len
                    }
                }
            }
        }.apply { name = "avp-logo-prune"; isDaemon = true }.start()
    }

    private fun cacheFileName(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val chars = CharArray(32)
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[b ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[b and 0x0F]
        }
        return "logo_${String(chars)}.img"
    }

    fun getFromMemory(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        return memoryCache.get(url)
    }

    suspend fun load(context: Context, url: String): ImageBitmap? {
        val clean = url.trim()
        if (clean.isBlank() || clean in failedUrls) return null
        if (!clean.startsWith("http://", ignoreCase = true) &&
            !clean.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        memoryCache.get(clean)?.let { return it }

        return withContext(Dispatchers.IO) {
            memoryCache.get(clean)?.let { return@withContext it }

            val cacheDir = File(context.cacheDir, "iptv_logos").apply { mkdirs() }
            pruneDiskCacheAsync(cacheDir)
            val diskFile = File(cacheDir, cacheFileName(clean))

            // Deduplicate concurrent loads for the same URL via striped mutex
            val urlLock = lockForUrl(clean)
            urlLock.withLock {
                memoryCache.get(clean)?.let { return@withLock it }
                if (clean in failedUrls) return@withLock null

                // 1. Try disk cache first
                if (diskFile.exists() && diskFile.length() > 32L &&
                    (System.currentTimeMillis() - diskFile.lastModified()) < DISK_TTL_MS
                ) {
                    runCatching { diskFile.readBytes() }.getOrNull()?.let { cachedBytes ->
                        decodeDownsampled(cachedBytes)?.let { bmp ->
                            memoryCache.put(clean, bmp)
                            return@withLock bmp
                        }
                    }
                }

                // 2. Download with bounded concurrency & background priority
                downloadSemaphore.withPermit {
                    memoryCache.get(clean)?.let { return@withPermit it }
                    val prevPriority = Process.getThreadPriority(Process.myTid())
                    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                    try {
                        val bytes = downloadBytes(clean)
                        if (bytes == null || bytes.size < 32) {
                            markFailed(clean)
                            return@withPermit null
                        }
                        val bmp = decodeDownsampled(bytes)
                        if (bmp != null) {
                            runCatching {
                                val tmp = File(cacheDir, "${diskFile.name}.${Process.myTid()}.tmp")
                                tmp.writeBytes(bytes)
                                if (!tmp.renameTo(diskFile)) {
                                    diskFile.writeBytes(bytes)
                                    tmp.delete()
                                }
                            }
                            memoryCache.put(clean, bmp)
                            bmp
                        } else {
                            markFailed(clean)
                            null
                        }
                    } finally {
                        runCatching { Process.setThreadPriority(prevPriority) }
                    }
                }
            }
        }
    }

    private fun downloadBytes(urlString: String): ByteArray? {
        return runCatching {
            var currentUrl = urlString
            var conn: HttpURLConnection? = null
            for (hop in 0 until 5) {
                val url = URL(currentUrl)
                val next = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3_000
                    readTimeout = 4_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "AVP-TV/1.0")
                }
                val code = next.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = next.getHeaderField("Location")
                    next.disconnect()
                    if (loc.isNullOrBlank()) return@runCatching null
                    currentUrl = URL(url, loc).toString()
                    continue
                }
                conn = next
                break
            }
            val activeConn = conn ?: return@runCatching null
            try {
                if (activeConn.responseCode !in 200..299) return@runCatching null
                val contentLength = activeConn.contentLength
                val maxBytes = 512 * 1024
                if (contentLength > maxBytes) return@runCatching null // Skip oversized >512KB images
                activeConn.inputStream.use { inp ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = inp.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) return@runCatching null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            } finally {
                activeConn.disconnect()
            }
        }.getOrNull()
    }

    private fun decodeDownsampled(bytes: ByteArray): ImageBitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            while ((bounds.outWidth / sample) > MAX_DIM_PX * 2 || (bounds.outHeight / sample) > MAX_DIM_PX * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            // Keep alpha channel for transparent PNG logos
            val isPngOrWebp = (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) ||
                (bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte())
            if (isPngOrWebp) {
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
        }.getOrNull()
    }
}
