package com.avp.tv.player

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Persists detected or manually chosen aspect/scale modes strictly per IPTV channel URL
 * so returning to a channel applies its ideal framing immediately (0ms) without re-running Stage 2.
 */
object IptvAspectCache {
    // v2: v1 stored Auto's detected framing as if the user had picked it (so channels reopened in
    // "Best Fit" instead of Auto). Detected results now live under AUTO_PREFIX keys instead.
    private const val FILE_NAME = "iptv_aspect_modes_v2.json"
    private const val AUTO_PREFIX = "auto|"
    private val lock = Any()
    private var loaded = false
    // LRU-capped at 500 channels so channel surfing never grows the JSON file unboundedly;
    // disk writes are offloaded to a single background thread outside synchronized(lock).
    private const val MAX_ENTRIES = 500
    private val cache = object : LinkedHashMap<String, AspectScaleMode>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AspectScaleMode>?): Boolean =
            size > MAX_ENTRIES
    }
    private val persistExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "avp-aspect-cache").apply { isDaemon = true }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val url = keys.next()
                val modeName = root.optString(url, "")
                val mode = AspectScaleMode.entries.firstOrNull { it.name == modeName }
                if (mode != null && mode != AspectScaleMode.AUTO) {
                    cache[url] = mode
                }
            }
        }
    }

    private fun getKey(context: Context, key: String): AspectScaleMode? = synchronized(lock) {
        ensureLoaded(context)
        cache[key]
    }

    private fun putKey(context: Context, key: String, mode: AspectScaleMode) {
        synchronized(lock) {
            ensureLoaded(context)
            if (cache[key] == mode) return
            cache[key] = mode
            persistLocked(context)
        }
    }

    /** Mode the user picked by hand for this channel, if any. */
    fun get(context: Context, streamUrl: String): AspectScaleMode? = getKey(context, streamUrl)

    /** Framing Auto detected for this channel last time (the channel still opens in Auto). */
    fun getDetected(context: Context, streamUrl: String): AspectScaleMode? = getKey(context, AUTO_PREFIX + streamUrl)

    fun putDetected(context: Context, streamUrl: String, mode: AspectScaleMode) {
        if (mode != AspectScaleMode.AUTO) putKey(context, AUTO_PREFIX + streamUrl, mode)
    }

    fun put(context: Context, streamUrl: String, mode: AspectScaleMode) {
        if (mode == AspectScaleMode.AUTO) remove(context, streamUrl) else putKey(context, streamUrl, mode)
    }

    fun remove(context: Context, streamUrl: String) {
        synchronized(lock) {
            ensureLoaded(context)
            if (cache.remove(streamUrl) != null) {
                persistLocked(context)
            }
        }
    }

    private fun persistLocked(context: Context) {
        val snapshot = LinkedHashMap(cache)
        val appCtx = context.applicationContext
        runCatching {
            persistExecutor.execute {
                runCatching {
                    val root = JSONObject()
                    for ((url, mode) in snapshot) {
                        root.put(url, mode.name)
                    }
                    val dir = appCtx.filesDir
                    val target = File(dir, FILE_NAME)
                    val tmp = File(dir, "$FILE_NAME.tmp")
                    tmp.writeText(root.toString())
                    if (!tmp.renameTo(target)) {
                        target.writeText(root.toString())
                        tmp.delete()
                    }
                }
            }
        }
    }
}
