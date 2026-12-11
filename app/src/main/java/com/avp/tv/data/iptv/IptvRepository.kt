package com.avp.tv.data.iptv

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.content.Context
import android.os.Process
import android.util.Log
import androidx.compose.runtime.Immutable
import com.avp.tv.data.model.FileFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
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

    private val deadFileLock = Any()

    fun loadPersistedDeadChannels(maxAgeMs: Long = 24L * 60L * 60L * 1000L): Map<String, Long> =
        synchronized(deadFileLock) {
            if (!deadCacheFile.exists()) return@synchronized emptyMap()
            runCatching {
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
    private var cachedCustomUrls: Set<String>? = null

    @Volatile
    var lastUpdatedMs: Long = 0L
        private set

    private fun stableUrlHash(url: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val chars = CharArray(16)
        for (i in 0 until 8) {
            val b = digest[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[b ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[b and 0x0F]
        }
        return String(chars)
    }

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
        if (!forceRefresh && cachedCustomUrls == customUrls) {
            memoryCache?.let { return@withContext Result.success(it) }
        }

        try {
            val loadStartMs = android.os.SystemClock.elapsedRealtime()
            val semaphore = Semaphore(6)
            val cleanCustomUrls = customUrls.map { it.trim() }.filter { it.isNotBlank() }.distinct()

            // Fetch all default + custom playlists concurrently in one coroutineScope, then merge in deterministic order
            val (defaultTexts, customTexts) = coroutineScope {
                val defaultDeferred = defaultPlaylists.map { (cacheName, url) ->
                    async {
                        semaphore.withPermit {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            fetchOrReadCache(cacheName, url, forceRefresh)
                        }
                    }
                }
                val customDeferred = cleanCustomUrls.map { cleanUrl ->
                    async {
                        semaphore.withPermit {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            fetchOrReadCache("custom_${stableUrlHash(cleanUrl)}", cleanUrl, forceRefresh)
                        }
                    }
                }
                defaultDeferred.awaitAll() to customDeferred.awaitAll()
            }

            val allChannels = ArrayList<IptvChannel>(16384)
            val seenUrls = HashSet<String>(16384)
            var anySuccess = false

            for (text in defaultTexts) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!text.isNullOrBlank()) {
                    anySuccess = true
                    for (ch in parseM3u(text)) {
                        if (seenUrls.add(ch.streamUrl)) {
                            allChannels.add(ch)
                        }
                    }
                }
            }
            for (text in customTexts) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!text.isNullOrBlank()) {
                    anySuccess = true
                    for (ch in parseM3u(text, defaultCountry = "Custom Playlist")) {
                        if (seenUrls.add(ch.streamUrl)) {
                            allChannels.add(ch)
                        }
                    }
                }
            }

            if (!anySuccess && allChannels.isEmpty()) {
                error(str(R.string.err_download_iptv))
            }

            val grouped = groupByCountry(allChannels)
            memoryCache = grouped
            cachedCustomUrls = customUrls.toSet()
            android.util.Log.i("IptvRepository", "Loaded ${allChannels.size} channels in ${android.os.SystemClock.elapsedRealtime() - loadStartMs} ms (forceRefresh=$forceRefresh)")
            lastUpdatedMs = cacheDir.listFiles()?.maxOfOrNull { it.lastModified() } ?: System.currentTimeMillis()
            Result.success(grouped)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    // Bounded LRU keeps at most 3 FAST services in RAM (disk cache makes reloads instant)
    private val sourceCache = android.util.LruCache<IptvSource, List<IptvCountryGroup>>(3)

    private val servicesCacheDir: File by lazy {
        // Separate from cacheDir so service lists don't affect the country lists' "is stale" check
        File(context.cacheDir, "iptv_services").apply { mkdirs() }
    }

    /**
     * Loads one FAST service ([IptvSource] other than COUNTRIES): its playlists are fetched in parallel
     * (disk-cached like the country lists) and grouped by region or genre. Group keys carry the
     * service label (see [IptvSource.groupKey]); each channel's `country` is its group key.
     */
    suspend fun loadSourceGroups(
        source: IptvSource,
        forceRefresh: Boolean = false
    ): Result<List<IptvCountryGroup>> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            sourceCache[source]?.let { return@withContext Result.success(it) }
        }
        try {
            val startMs = android.os.SystemClock.elapsedRealtime()
            val semaphore = Semaphore(6)
            val texts = coroutineScope {
                source.playlists.mapIndexed { idx, playlist ->
                    async {
                        semaphore.withPermit {
                            playlist to fetchOrReadCache("${source.name.lowercase()}_$idx", playlist.url, forceRefresh, servicesCacheDir)
                        }
                    }
                }.awaitAll()
            }
            val other = str(R.string.iptv_group_other)
            val seenUrls = HashSet<String>()
            val byGroup = LinkedHashMap<String, MutableList<IptvChannel>>()
            var anySuccess = false
            for ((playlist, text) in texts) {
                if (text.isNullOrBlank()) continue
                anySuccess = true
                for (ch in parseM3u(text, defaultCountry = playlist.region.orEmpty(), groupTitleAsCategory = true)) {
                    if (!seenUrls.add(ch.streamUrl)) continue
                    val name = playlist.fixedGroup ?: when (source.grouping) {
                        IptvGrouping.REGION -> playlist.region ?: ch.category.ifBlank { other }
                        IptvGrouping.GENRE -> ch.category.ifBlank { playlist.region ?: other }
                    }
                    val key = source.groupKey(name)
                    byGroup.getOrPut(key) { ArrayList() }.add(ch.copy(country = key))
                }
            }
            if (!anySuccess) error(str(R.string.err_download_iptv))
            val groups = byGroup.map { (key, list) ->
                IptvCountryGroup(
                    country = key,
                    channels = list.sortedWith { a, b -> FileFormatUtils.naturalCompare(a.name, b.name) }
                )
            }.sortedWith { a, b ->
                val an = IptvSource.displayName(a.country)
                val bn = IptvSource.displayName(b.country)
                when {
                    an == other && bn != other -> 1
                    bn == other && an != other -> -1
                    else -> FileFormatUtils.naturalCompare(an, bn)
                }
            }
            sourceCache.put(source, groups)
            Log.i("IptvRepository", "Loaded ${source.label}: ${groups.sumOf { it.channels.size }} channels in ${groups.size} groups in ${android.os.SystemClock.elapsedRealtime() - startMs} ms")
            Result.success(groups)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun clearMemoryCache() {
        memoryCache = null
        cachedCustomUrls = null
        sourceCache.evictAll()
    }

    /** Called from Application.onTrimMemory to free cached playlists on low-RAM TV sticks. */
    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            clearMemoryCache()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            sourceCache.evictAll()
        }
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
                val conn = openConnectionWithRedirects(
                    urlString = streamUrl,
                    connectTimeoutMs = 2_500,
                    readTimeoutMs = 2_500,
                    acceptHeader = "*/*"
                ) ?: return@runCatching false
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) return@runCatching false

                    val contentType = conn.contentType?.lowercase().orEmpty()
                    val finalUrl = conn.url?.toString() ?: streamUrl
                    val isPlaylist = finalUrl.contains(".m3u", ignoreCase = true) ||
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

    private fun openConnectionWithRedirects(
        urlString: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        acceptHeader: String? = null
    ): HttpURLConnection? {
        var currentUrl = urlString
        for (hop in 0 until 5) {
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "AVP-TV/1.0")
                if (acceptHeader != null) setRequestProperty("Accept", acceptHeader)
            }
            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return null
                currentUrl = URL(url, loc).toString()
                continue
            }
            return conn
        }
        return null
    }

    private fun fetchOrReadCache(cacheName: String, urlString: String, forceRefresh: Boolean, dir: File = cacheDir): String? {
        val cacheFile = File(dir, "$cacheName.m3u")
        val maxAgeMs = 24L * 60L * 60L * 1000L // 24 hours
        if (!forceRefresh && cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified()) < maxAgeMs) {
            runCatching { return cacheFile.readText() }
        }

        val downloaded = downloadText(urlString)
        if (!downloaded.isNullOrBlank()) {
            runCatching {
                val tmp = File(dir, "$cacheName.${Thread.currentThread().id}.tmp")
                tmp.writeText(downloaded)
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(downloaded)
                    tmp.delete()
                }
            }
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
            val conn = openConnectionWithRedirects(
                urlString = urlString,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000
            ) ?: return@runCatching null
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
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
        private val SERVICE_GROUP_NOISE = setOf(
            "undefined", "uncategorized", "other", "vidaa", "freelivesports", "general"
        )

        /** Extracts `attr="value"` from the header portion [0, endExclusive) case-insensitively without regex overhead. */
        private fun extractAttr(line: String, endExclusive: Int, key: String): String {
            var searchFrom = 0
            while (searchFrom < endExclusive) {
                val idx = line.indexOf(key, startIndex = searchFrom, ignoreCase = true)
                if (idx < 0 || idx >= endExclusive) return ""
                val boundaryOk = idx == 0 || (!line[idx - 1].isLetterOrDigit() && line[idx - 1] != '-')
                var pos = idx + key.length
                if (boundaryOk) {
                    while (pos < endExclusive && line[pos] == ' ') pos++
                    if (pos < endExclusive && line[pos] == '=') {
                        pos++
                        while (pos < endExclusive && line[pos] == ' ') pos++
                        if (pos < endExclusive && line[pos] == '"') {
                            val valStart = pos + 1
                            val valEnd = line.indexOf('"', valStart)
                            if (valEnd in valStart..endExclusive) {
                                return line.substring(valStart, valEnd).trim()
                            }
                            return ""
                        }
                    }
                }
                searchFrom = idx + key.length
            }
            return ""
        }

        /** Finds the first ',' outside double-quoted attribute values so titles with commas stay intact. */
        private fun findExtinfTitleComma(line: String): Int {
            var inQuotes = false
            for (i in line.indices) {
                when (line[i]) {
                    '"' -> inQuotes = !inQuotes
                    ',' -> if (!inQuotes) return i
                }
            }
            return -1
        }

        /**
         * @param groupTitleAsCategory for service playlists: group-title is a genre, not a country. Every
         *        channel gets [defaultCountry] and the cleaned group-title (or a guessed genre) as category.
         */
        fun parseM3u(
            content: String,
            defaultCountry: String = "International",
            groupTitleAsCategory: Boolean = false
        ): List<IptvChannel> {
            val result = ArrayList<IptvChannel>(2048)
            var pendingName: String? = null
            var pendingCountry: String = defaultCountry
            var pendingCategory: String = ""
            var pendingLogo: String = ""

            content.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEach

                if (line.startsWith("#EXTINF", ignoreCase = true)) {
                    val commaIdx = findExtinfTitleComma(line)
                    val attrEnd = if (commaIdx >= 0) commaIdx else line.length
                    pendingName = if (commaIdx >= 0 && commaIdx < line.lastIndex) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        ""
                    }

                    val rawGroup = extractAttr(line, attrEnd, "group-title")
                    pendingLogo = extractAttr(line, attrEnd, "tvg-logo")

                    if (groupTitleAsCategory) {
                        pendingCountry = defaultCountry
                        pendingCategory = cleanServiceGroup(rawGroup).ifBlank { inferCategoryFromName(pendingName.orEmpty()) }
                        return@forEach
                    }

                    val semi = rawGroup.indexOf(';')
                    val primaryGroup = if (semi >= 0) rawGroup.substring(0, semi).trim() else rawGroup
                    val secondaryGroup = if (semi >= 0) rawGroup.substring(semi + 1).trim() else ""
                    val rawCountryAttr = if (primaryGroup.isBlank()) extractAttr(line, attrEnd, "tvg-country") else ""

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

        private val CATEGORY_KEYWORDS: Map<String, String> = mapOf(
            "news" to "News", "cnn" to "News", "bbc" to "News", "cnbc" to "News",
            "msnbc" to "News", "bloomberg" to "News", "euronews" to "News",
            "weather" to "News", "24/7" to "News", "noticias" to "News", "info" to "News",
            "sport" to "Sports", "sports" to "Sports", "espn" to "Sports", "football" to "Sports",
            "soccer" to "Sports", "nba" to "Sports", "nfl" to "Sports", "mlb" to "Sports",
            "nhl" to "Sports", "racing" to "Sports", "golf" to "Sports", "tennis" to "Sports",
            "fight" to "Sports", "boxing" to "Sports", "wrestling" to "Sports", "cricket" to "Sports",
            "movie" to "Movies", "movies" to "Movies", "cinema" to "Movies", "film" to "Movies",
            "films" to "Movies", "cine" to "Movies", "thriller" to "Movies", "horror" to "Movies",
            "action" to "Movies", "western" to "Movies", "classic" to "Movies",
            "music" to "Music", "mtv" to "Music", "vh1" to "Music", "hits" to "Music",
            "rock" to "Music", "jazz" to "Music", "radio" to "Music", "pop" to "Music", "country" to "Music",
            "kids" to "Kids", "cartoon" to "Kids", "nick" to "Kids", "disney" to "Kids",
            "junior" to "Kids", "baby" to "Kids", "anime" to "Kids", "toon" to "Kids",
            "doc" to "Documentary", "docs" to "Documentary", "documentary" to "Documentary",
            "history" to "Documentary", "nature" to "Documentary", "science" to "Documentary",
            "discovery" to "Documentary", "travel" to "Documentary", "food" to "Documentary", "cooking" to "Documentary",
            "comedy" to "Entertainment", "drama" to "Entertainment", "series" to "Entertainment",
            "show" to "Entertainment", "tv" to "Entertainment", "entertainment" to "Entertainment"
        )

        private fun inferCategoryFromName(name: String): String {
            if (name.isBlank()) return ""
            val lower = name.lowercase()
            if (lower.contains("al jazeera") || lower.contains("sky news") || lower.contains("fox news")) return "News"
            if (lower.contains("nat geo")) return "Documentary"
            var bestPriority = Int.MAX_VALUE
            var bestCat = ""

            fun considerToken(token: String) {
                val cat = CATEGORY_KEYWORDS[token] ?: return
                val prio = when (cat) {
                    "News" -> 0
                    "Sports" -> 1
                    "Movies" -> 2
                    "Music" -> 3
                    "Kids" -> 4
                    "Documentary" -> 5
                    else -> 6
                }
                if (prio < bestPriority) {
                    bestPriority = prio
                    bestCat = cat
                }
            }

            var i = 0
            val len = name.length
            while (i < len) {
                while (i < len && !name[i].isLetterOrDigit() && name[i] != '/') i++
                val start = i
                while (i < len && (name[i].isLetterOrDigit() || name[i] == '/')) i++
                if (i > start) {
                    val fullToken = lower.substring(start, i)
                    val prevBest = bestPriority
                    considerToken(fullToken)
                    if (bestPriority == 0) return bestCat
                    // Also split letter<->digit and CamelCase transitions (e.g. "ESPN2", "BBC1", "SkySports", "Movies4U")
                    if (bestPriority == prevBest) {
                        var subStart = start
                        for (k in start + 1 until i) {
                            val prev = name[k - 1]
                            val cur = name[k]
                            val boundary = (prev.isLetter() != cur.isLetter()) ||
                                (prev.isLowerCase() && cur.isUpperCase())
                            if (boundary) {
                                considerToken(lower.substring(subStart, k))
                                if (bestPriority == 0) return bestCat
                                subStart = k
                            }
                        }
                        if (subStart > start) {
                            considerToken(lower.substring(subStart, i))
                            if (bestPriority == 0) return bestCat
                        }
                    }
                }
            }
            return bestCat
        }

        /**
         * Service playlists label genres in assorted ways: "XUMO🇺🇸: Local News", "🇺🇸 LᴏᴄᴀʟNᴏᴡ: Sports",
         * "Crime &amp; Mystery", or just the service name. Returns a plain genre, or "" when there is none.
         */
        private fun cleanServiceGroup(raw: String): String {
            var g = if (raw.contains('&')) {
                raw.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"").trim()
            } else {
                raw.trim()
            }
            if (g.contains(": ")) g = g.substringAfterLast(": ")
            g = g.trimStart { !it.isLetterOrDigit() }.trim()
            if (g.length == 2 && g.all { it.isLetter() }) return "National" // i.mjh.nz "Au" / "Nz"
            return if (g.lowercase() in SERVICE_GROUP_NOISE) "" else g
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
