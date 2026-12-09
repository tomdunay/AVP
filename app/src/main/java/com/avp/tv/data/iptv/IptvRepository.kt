package com.avp.tv.data.iptv

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.content.Context
import android.os.Process
import android.util.Log
import androidx.compose.runtime.Immutable
import com.avp.tv.data.model.FileFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val IPTV_TAG = "AVP_IPTV"

@Immutable
data class IptvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val country: String,
    val category: String = "",
    val logoUrl: String = ""
) {
    val firstLetter: Char
        get() {
            val ch = name.trimStart().firstOrNull()?.uppercaseChar() ?: '#'
            return if (ch in 'A'..'Z') ch else '#'
        }
}

@Immutable
data class IptvCountryGroup(
    val country: String,
    val channels: List<IptvChannel>
)

/**
 * Fetches, caches, and parses legitimate public free-to-air (FTA) & FAST M3U playlists
 * (iptv-org country index, Free-TV/IPTV, plus user-added custom M3U URLs),
 * grouped cleanly by country of origin.
 */
class IptvRepository(private val context: Context) {

    private val defaultPlaylists = listOf(
        "iptv_org_country" to "https://iptv-org.github.io/iptv/index.country.m3u",
        "free_tv_iptv" to "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"
    )

    private val cacheDir: File by lazy {
        File(context.cacheDir, "iptv_playlists").apply { mkdirs() }
    }

    private val deadCacheFile: File by lazy {
        File(context.filesDir, "iptv_dead_streams.json")
    }

    fun loadPersistedDeadChannels(maxAgeMs: Long = 24L * 60L * 60L * 1000L): Map<String, Long> {
        if (!deadCacheFile.exists()) return emptyMap()
        return runCatching {
            val now = System.currentTimeMillis()
            val root = JSONObject(deadCacheFile.readText())
            val map = HashMap<String, Long>(root.length())
            val keys = root.keys()
            while (keys.hasNext()) {
                val url = keys.next()
                val ts = root.optLong(url, 0L)
                if (ts > 0L && (now - ts) < maxAgeMs) {
                    map[url] = ts
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private val deadFileLock = Any()

    fun savePersistedDeadChannels(deadMap: Map<String, Long>, maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
        synchronized(deadFileLock) {
            runCatching {
                val now = System.currentTimeMillis()
                val root = JSONObject()
                for ((url, ts) in deadMap) {
                    if (ts > 0L && (now - ts) < maxAgeMs) {
                        root.put(url, ts)
                    }
                }
                val tmp = File(deadCacheFile.parentFile, "${deadCacheFile.name}.tmp")
                tmp.writeText(root.toString())
                if (!tmp.renameTo(deadCacheFile)) {
                    deadCacheFile.writeText(root.toString())
                    tmp.delete()
                }
            }
        }
    }

    @Volatile
    private var memoryCache: List<IptvCountryGroup>? = null

    @Volatile
    var lastUpdatedMs: Long = 0L
        private set

    suspend fun isCacheStale(maxAgeMs: Long = 12L * 60L * 60L * 1000L): Boolean = withContext(Dispatchers.IO) {
        val newestFile = cacheDir.listFiles()?.maxOfOrNull { it.lastModified() } ?: 0L
        if (newestFile == 0L) return@withContext true
        lastUpdatedMs = newestFile
        (System.currentTimeMillis() - newestFile) >= maxAgeMs
    }

    suspend fun loadCountryGroups(
        customUrls: Set<String> = emptySet(),
        forceRefresh: Boolean = false
    ): Result<List<IptvCountryGroup>> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            memoryCache?.let { return@withContext Result.success(it) }
        }

        runCatching {
            val loadStartMs = android.os.SystemClock.elapsedRealtime()
            val allChannels = ArrayList<IptvChannel>(4096)
            val seenUrls = HashSet<String>(4096)
            var anySuccess = false

            // 1. Default curated free-to-air playlists
            for ((cacheName, url) in defaultPlaylists) {
                val text = fetchOrReadCache(cacheName, url, forceRefresh)
                if (!text.isNullOrBlank()) {
                    anySuccess = true
                    val parsed = parseM3u(text)
                    for (ch in parsed) {
                        if (seenUrls.add(ch.streamUrl)) {
                            allChannels.add(ch)
                        }
                    }
                }
            }

            // 2. User-added custom M3U playlists
            customUrls.forEachIndexed { idx, url ->
                val cleanUrl = url.trim()
                if (cleanUrl.isNotBlank()) {
                    val text = fetchOrReadCache("custom_${cleanUrl.hashCode()}_$idx", cleanUrl, forceRefresh)
                    if (!text.isNullOrBlank()) {
                        anySuccess = true
                        val parsed = parseM3u(text, defaultCountry = "Custom Playlist")
                        for (ch in parsed) {
                            if (seenUrls.add(ch.streamUrl)) {
                                allChannels.add(ch)
                            }
                        }
                    }
                }
            }

            if (!anySuccess && allChannels.isEmpty()) {
                error(str(R.string.err_download_iptv))
            }

            val grouped = groupByCountry(allChannels)
            memoryCache = grouped
            android.util.Log.i("IptvRepository", "Loaded ${allChannels.size} channels in ${android.os.SystemClock.elapsedRealtime() - loadStartMs} ms (forceRefresh=$forceRefresh)")
            lastUpdatedMs = cacheDir.listFiles()?.maxOfOrNull { it.lastModified() } ?: System.currentTimeMillis()
            grouped
        }
    }

    fun clearMemoryCache() {
        memoryCache = null
    }

    /**
     * Lightweight stream liveness probe (2.5s timeout, reads at most ~512 bytes).
     * Verifies HTTP 2xx and, for HLS playlists, confirms #EXTM3U header (rejecting HTML error/geo-block pages).
     */
    suspend fun probeStreamAlive(streamUrl: String): Boolean = withContext(Dispatchers.IO) {
        if (!streamUrl.startsWith("http://", ignoreCase = true) &&
            !streamUrl.startsWith("https://", ignoreCase = true)
        ) {
            // Non-HTTP protocols (rtsp/rtmp) cannot be probed with HttpURLConnection — assume alive
            return@withContext true
        }
        val prevPriority = Process.getThreadPriority(Process.myTid())
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        try {
            runCatching {
                val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 2_500
                    readTimeout = 2_500
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AVP-TV/1.0")
                    setRequestProperty("Accept", "*/*")
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) return@runCatching false

                    val contentType = conn.contentType?.lowercase().orEmpty()
                    val isPlaylist = streamUrl.contains(".m3u", ignoreCase = true) ||
                        contentType.contains("mpegurl") ||
                        contentType.contains("text/")

                    conn.inputStream.use { inp ->
                        if (isPlaylist) {
                            val buf = ByteArray(512)
                            val n = inp.read(buf)
                            if (n <= 0) return@runCatching false
                            val head = String(buf, 0, n, Charsets.UTF_8)
                            head.contains("#EXTM3U", ignoreCase = true) || head.contains("#EXT", ignoreCase = true)
                        } else {
                            // Raw TS / media stream: verify at least 1 byte arrives
                            inp.read() >= 0
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)
        } finally {
            runCatching { Process.setThreadPriority(prevPriority) }
        }
    }

    private fun fetchOrReadCache(cacheName: String, urlString: String, forceRefresh: Boolean): String? {
        val cacheFile = File(cacheDir, "$cacheName.m3u")
        val maxAgeMs = 24L * 60L * 60L * 1000L // 24 hours
        if (!forceRefresh && cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified()) < maxAgeMs) {
            runCatching { return cacheFile.readText() }
        }

        val downloaded = downloadText(urlString)
        if (!downloaded.isNullOrBlank()) {
            runCatching { cacheFile.writeText(downloaded) }
            return downloaded
        }

        // Fallback to stale cache if offline
        if (cacheFile.exists()) {
            return runCatching { cacheFile.readText() }.getOrNull()
        }
        return null
    }

    private fun downloadText(urlString: String): String? {
        return runCatching {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AVP-TV/1.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    Log.w(IPTV_TAG, "HTTP ${conn.responseCode} fetching $urlString")
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            Log.w(IPTV_TAG, "Failed to download $urlString: ${it.message}")
        }.getOrNull()
    }

    companion object {
        private val GROUP_TITLE_REGEX = Regex("""group-title="([^"]*)"""")
        private val TVG_LOGO_REGEX = Regex("""tvg-logo="([^"]*)"""")
        private val TVG_COUNTRY_REGEX = Regex("""tvg-country="([^"]*)"""")

        fun parseM3u(content: String, defaultCountry: String = "International"): List<IptvChannel> {
            val result = ArrayList<IptvChannel>(1024)
            var pendingName: String? = null
            var pendingCountry: String = defaultCountry
            var pendingCategory: String = ""
            var pendingLogo: String = ""

            content.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEach

                if (line.startsWith("#EXTINF", ignoreCase = true)) {
                    val commaIdx = line.lastIndexOf(',')
                    pendingName = if (commaIdx >= 0 && commaIdx < line.lastIndex) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        ""
                    }

                    val rawGroup = GROUP_TITLE_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    val rawCountryAttr = TVG_COUNTRY_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    pendingLogo = TVG_LOGO_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()

                    val primaryGroup = rawGroup.substringBefore(';').trim()
                    val secondaryGroup = if (rawGroup.contains(';')) rawGroup.substringAfter(';').trim() else ""

                    pendingCountry = normalizeCountryName(
                        when {
                            primaryGroup.isNotBlank() -> primaryGroup
                            rawCountryAttr.isNotBlank() -> rawCountryAttr
                            else -> defaultCountry
                        }
                    )
                    pendingCategory = secondaryGroup.ifBlank { inferCategoryFromName(pendingName.orEmpty()) }
                } else if (!line.startsWith("#") && pendingName != null) {
                    val url = line
                    if (url.startsWith("http://", ignoreCase = true) ||
                        url.startsWith("https://", ignoreCase = true) ||
                        url.startsWith("rtsp://", ignoreCase = true) ||
                        url.startsWith("rtmp://", ignoreCase = true)
                    ) {
                        val name = pendingName!!.ifBlank { url.substringAfterLast('/').ifBlank { "Live Channel" } }
                        result.add(
                            IptvChannel(
                                id = url,
                                name = name,
                                streamUrl = url,
                                country = pendingCountry,
                                category = pendingCategory,
                                logoUrl = pendingLogo
                            )
                        )
                    }
                    pendingName = null
                    pendingCountry = defaultCountry
                    pendingCategory = ""
                    pendingLogo = ""
                }
            }
            return result
        }

        fun groupByCountry(channels: List<IptvChannel>): List<IptvCountryGroup> {
            val map = LinkedHashMap<String, MutableList<IptvChannel>>()
            for (ch in channels) {
                map.getOrPut(ch.country) { ArrayList() }.add(ch)
            }
            return map.entries
                .map { (country, list) ->
                    IptvCountryGroup(
                        country = country,
                        channels = list.sortedWith { a, b -> FileFormatUtils.naturalCompare(a.name, b.name) }
                    )
                }
                .sortedWith { a, b ->
                    when {
                        a.country == "International" && b.country != "International" -> 1
                        b.country == "International" && a.country != "International" -> -1
                        else -> FileFormatUtils.naturalCompare(a.country, b.country)
                    }
                }
        }

        private fun inferCategoryFromName(name: String): String {
            val lower = name.lowercase()
            return when {
                lower.contains("news") || lower.contains("cnn") || lower.contains("bbc") ||
                    lower.contains("cnbc") || lower.contains("msnbc") || lower.contains("bloomberg") ||
                    lower.contains("al jazeera") || lower.contains("euronews") || lower.contains("sky news") ||
                    lower.contains("fox news") || lower.contains("weather") || lower.contains("24/7") ||
                    lower.contains("noticias") || lower.contains("info") -> "News"
                lower.contains("sport") || lower.contains("espn") || lower.contains("football") ||
                    lower.contains("soccer") || lower.contains("nba") || lower.contains("nfl") ||
                    lower.contains("mlb") || lower.contains("nhl") || lower.contains("racing") ||
                    lower.contains("golf") || lower.contains("tennis") || lower.contains("fight") ||
                    lower.contains("boxing") || lower.contains("wrestling") || lower.contains("cricket") -> "Sports"
                lower.contains("movie") || lower.contains("cinema") || lower.contains("film") ||
                    lower.contains("cine") || lower.contains("thriller") || lower.contains("horror") ||
                    lower.contains("action") || lower.contains("western") || lower.contains("classic") -> "Movies"
                lower.contains("music") || lower.contains("mtv") || lower.contains("vh1") ||
                    lower.contains("hits") || lower.contains("rock") || lower.contains("jazz") ||
                    lower.contains("radio") || lower.contains("pop") || lower.contains("country") -> "Music"
                lower.contains("kids") || lower.contains("cartoon") || lower.contains("nick") ||
                    lower.contains("disney") || lower.contains("junior") || lower.contains("baby") ||
                    lower.contains("anime") || lower.contains("toon") -> "Kids"
                lower.contains("doc") || lower.contains("history") || lower.contains("nature") ||
                    lower.contains("science") || lower.contains("discovery") || lower.contains("nat geo") ||
                    lower.contains("travel") || lower.contains("food") || lower.contains("cooking") -> "Documentary"
                lower.contains("comedy") || lower.contains("drama") || lower.contains("series") ||
                    lower.contains("show") || lower.contains("tv") || lower.contains("entertainment") -> "Entertainment"
                else -> ""
            }
        }

        private fun normalizeCountryName(raw: String): String {
            val cleaned = raw.trim()
            if (cleaned.isBlank() ||
                cleaned.equals("Undefined", ignoreCase = true) ||
                cleaned.equals("Uncategorized", ignoreCase = true) ||
                cleaned.equals("Other", ignoreCase = true)
            ) {
                return "International"
            }
            return cleaned
        }
    }
}
