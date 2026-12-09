package com.avp.tv.data.iptv

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Process
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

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

    private val memoryCacheBytes: Int = (Runtime.getRuntime().maxMemory() / 32L)
        .coerceIn(4L * 1024 * 1024, 12L * 1024 * 1024).toInt()

    // Sized by bytes, not count: one 256x256 ARGB logo is 256 KB, so a count of 180 could reach ~46 MB.
    private val memoryCache = object : LruCache<String, ImageBitmap>(memoryCacheBytes) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * (if (value.config == androidx.compose.ui.graphics.ImageBitmapConfig.Argb8888) 4 else 2))
                .coerceAtLeast(1)
    }

    /** Called from Application.onTrimMemory: drop logos (they reload from the disk cache). */
    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            memoryCache.evictAll()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            memoryCache.trimToSize(memoryCacheBytes / 2)
        }
    }
    private val failedUrls = ConcurrentHashMap.newKeySet<String>()
    private val downloadSemaphore = Semaphore(permits = 6)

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
            val diskFile = File(cacheDir, "logo_${clean.hashCode().toUInt().toString(16)}.img")

            // 1. Try disk cache first
            if (diskFile.exists() && diskFile.length() > 32L &&
                (System.currentTimeMillis() - diskFile.lastModified()) < DISK_TTL_MS
            ) {
                runCatching { diskFile.readBytes() }.getOrNull()?.let { cachedBytes ->
                    decodeDownsampled(cachedBytes)?.let { bmp ->
                        memoryCache.put(clean, bmp)
                        return@withContext bmp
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
                        failedUrls.add(clean)
                        return@withPermit null
                    }
                    val bmp = decodeDownsampled(bytes)
                    if (bmp != null) {
                        runCatching { diskFile.writeBytes(bytes) }
                        memoryCache.put(clean, bmp)
                        bmp
                    } else {
                        failedUrls.add(clean)
                        null
                    }
                } finally {
                    runCatching { Process.setThreadPriority(prevPriority) }
                }
            }
        }
    }

    private fun downloadBytes(urlString: String): ByteArray? {
        return runCatching {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 4_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AVP-TV/1.0")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val contentLength = conn.contentLength
                val maxBytes = 512 * 1024
                if (contentLength > maxBytes) return@runCatching null // Skip oversized >512KB images
                conn.inputStream.use { inp ->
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
                conn.disconnect()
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
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
            // Keep alpha channel for transparent PNG logos
            val isPngOrWebp = (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) ||
                (bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte())
            if (isPngOrWebp) {
                opts.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
        }.getOrNull()
    }
}
