package com.avp.tv.player

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Only the viewer's explicit scale override persists across live programs. */
object IptvAspectCache {
    private const val FILE_NAME = "iptv_aspect_modes_v2.json"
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
                // Skip cached guesses from both older Auto versions. Keep manual keys.
                if (url.startsWith("auto|") || url.startsWith("zoom|") ||
                    url.startsWith("auto2|") || url.startsWith("zoom2|")) continue
                val modeName = root.optString(url, "")
                val mode = AspectScaleMode.entries.firstOrNull { it.name == modeName }
                if (mode != null && mode != AspectScaleMode.AUTO) {
                    cache[url] = mode
                }
            }
        }
    }

    fun get(context: Context, streamUrl: String): AspectScaleMode? = synchronized(lock) {
        ensureLoaded(context)
        cache[streamUrl]
    }

    fun put(context: Context, streamUrl: String, mode: AspectScaleMode) {
        synchronized(lock) {
            ensureLoaded(context)
            if (mode == AspectScaleMode.AUTO) {
                if (cache.remove(streamUrl) == null) return
            } else {
                if (cache[streamUrl] == mode) return
                cache[streamUrl] = mode
            }
            persistLocked(context)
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
