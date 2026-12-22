package com.avp.tv.data.iptv

import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Immutable
import com.avp.tv.R
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.i18n.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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

    private fun File.writeTextAtomic(text: String, tmpName: String = "$name.tmp") {
        val tmp = File(parentFile, tmpName)
        tmp.writeText(text)
        if (!tmp.renameTo(this)) {
            writeText(text)
            tmp.delete()
        }
    }

    fun loadPersistedDeadChannels(maxAgeMs: Long = ONE_DAY_MS): Map<String, Long> =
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

    fun savePersistedDeadChannels(deadMap: Map<String, Long>, maxAgeMs: Long = ONE_DAY_MS) {
        synchronized(deadFileLock) {
            runCatching {
                val now = System.currentTimeMillis()
                val root = JSONObject()
                for ((url, ts) in deadMap) {
                    if (ts > 0L && (now - ts) < maxAgeMs) {
                        root.put(url, ts)
                    }
                }
                deadCacheFile.writeTextAtomic(root.toString())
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
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val chars = CharArray(16)
        for (i in 0 until 8) {
            val b = digest[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[b ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[b and 0x0F]
        }
        return String(chars)
    }

    private fun sources(urls: Set<String>) = defaultPlaylists + urls.map { it.trim() }
        .filter { it.isNotEmpty() }.distinct().map { ("custom_" + stableUrlHash(it)) to it }

    private fun serviceCacheName(source: IptvSource, index: Int) = "${source.name.lowercase()}_$index"

    suspend fun isCacheStale(source: IptvSource = IptvSource.COUNTRIES): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (source != IptvSource.COUNTRIES) return@withContext source.playlists.indices.any { index ->
            now - File(servicesCacheDir, serviceCacheName(source, index) + ".m3u").lastModified() !in 0 until ONE_DAY_MS
        }
        sources(cachedCustomUrls.orEmpty()).any { (name, _) ->
            now - File(cacheDir, "$name.m3u").lastModified() !in 0 until COUNTRY_TTL_MS
        }
    }

    /**
     * Returns saved playlists at once, however old. Callers check [isCacheStale] and call again with
     * [refreshStale] to update them; only a playlist that was never saved is downloaded first.
     */
    suspend fun loadCountryGroups(
        customUrls: Set<String> = emptySet(),
        refreshStale: Boolean = false,
        forceRefresh: Boolean = false
    ): Result<List<IptvCountryGroup>> = withContext(Dispatchers.IO) {
        if (!forceRefresh && !refreshStale && cachedCustomUrls == customUrls) {
            memoryCache?.let { return@withContext Result.success(it) }
        }

        try {
            val loadStartMs = SystemClock.elapsedRealtime()
            val semaphore = Semaphore(6)
            val jobs = sources(customUrls)
            val files = coroutineScope {
                jobs.map { (cacheName, url) ->
                    async {
                        semaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            fetchOrReadCache(cacheName, url, forceRefresh, ttl = COUNTRY_TTL_MS, allowStale = !refreshStale)
                        }
                    }
                }.awaitAll()
            }
            val allChannels = ArrayList<IptvChannel>(16384)
            val seenUrls = HashSet<String>(16384)
            for ((index, file) in files.withIndex()) {
                if (file == null) continue
                val country = if (index < defaultPlaylists.size) "International" else "Custom Playlist"
                for (ch in readPlaylist(file, country, false)) {
                    if (seenUrls.add(ch.streamUrl)) allChannels.add(ch)
                }
            }
            if (allChannels.isEmpty()) error(str(R.string.err_download_iptv))

            val grouped = groupByCountry(allChannels)
            memoryCache = grouped
            cachedCustomUrls = customUrls.toSet()
            Log.i(IPTV_TAG, "Loaded ${allChannels.size} channels in ${android.os.SystemClock.elapsedRealtime() - loadStartMs} ms (forceRefresh=$forceRefresh)")
            lastUpdatedMs = cacheDir.listFiles()?.maxOfOrNull { it.lastModified() } ?: System.currentTimeMillis()
            Result.success(grouped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    // Bounded LRU keeps at most 3 FAST services in RAM (disk cache makes reloads instant)
    private val sourceCache = LruCache<IptvSource, List<IptvCountryGroup>>(3)

    private val servicesCacheDir: File by lazy {
        // Separate from cacheDir so service lists don't affect the country lists' "is stale" check
        File(context.cacheDir, "iptv_services").apply { mkdirs() }
    }

    /**
     * Loads one FAST service ([IptvSource] other than COUNTRIES): its playlists are fetched in parallel
     * (disk-cached like the country lists) and grouped by region or genre. Group keys carry the
     * service label (see [IptvSource.groupKey]); each channel's `country` is its group key.
     * As in [loadCountryGroups], saved lists are used however old unless [refreshStale] is set.
     */
    suspend fun loadSourceGroups(
        source: IptvSource,
        forceRefresh: Boolean = false,
        refreshStale: Boolean = false
    ): Result<List<IptvCountryGroup>> = withContext(Dispatchers.IO) {
        if (!forceRefresh && !refreshStale) {
            sourceCache[source]?.let { return@withContext Result.success(it) }
        }
        try {
            val startMs = SystemClock.elapsedRealtime()
            val semaphore = Semaphore(6)
            val files = coroutineScope {
                source.playlists.mapIndexed { idx, playlist ->
                    async {
                        semaphore.withPermit {
                            playlist to fetchOrReadCache(serviceCacheName(source, idx), playlist.url, forceRefresh,
                                servicesCacheDir, allowStale = !refreshStale)
                        }
                    }
                }.awaitAll()
            }
            val other = str(R.string.iptv_group_other)
            val seenUrls = HashSet<String>()
            val byGroup = LinkedHashMap<String, MutableList<IptvChannel>>()
            for ((playlist, file) in files) {
                if (file == null) continue
                for (ch in readPlaylist(file, playlist.region.orEmpty(), true)) {
                    if (!seenUrls.add(ch.streamUrl)) continue
                    val name = playlist.fixedGroup ?: when (source.grouping) {
                        IptvGrouping.REGION -> playlist.region ?: ch.category.ifBlank { other }
                        IptvGrouping.GENRE -> ch.category.ifBlank { playlist.region ?: other }
                    }
                    val key = source.groupKey(name)
                    byGroup.getOrPut(key) { ArrayList() }.add(ch.copy(country = key))
                }
            }
            if (byGroup.isEmpty()) error(str(R.string.err_download_iptv))
            val groups = sortChannelGroups(byGroup, trailingLabel = other) { IptvSource.displayName(it) }
            sourceCache.put(source, groups)
            Log.i(IPTV_TAG, "Loaded ${source.label}: ${groups.sumOf { it.channels.size }} channels in ${groups.size} groups in ${android.os.SystemClock.elapsedRealtime() - startMs} ms")
            Result.success(groups)
        } catch (e: CancellationException) {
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
    @Suppress("DEPRECATION") // still sent by the Android versions AVP supports
    fun trimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            clearMemoryCache()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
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

    /** Keep concurrent downloads on disk. Parse one source at a time in playlist order. */
    private suspend fun fetchOrReadCache(
        cacheName: String, urlString: String, forceRefresh: Boolean, dir: File = cacheDir,
        ttl: Long = ONE_DAY_MS, allowStale: Boolean = false
    ): File? {
        val cache = File(dir, "$cacheName.m3u")
        val stale = cache.takeIf { it.isFile && it.length() > 0 }
        if (stale != null && canUseSaved(System.currentTimeMillis() - stale.lastModified(), ttl, forceRefresh, allowStale)) {
            return stale
        }
        try {
            val connection = openConnectionWithRedirects(urlString, 10_000, 15_000) ?: return stale
            try {
                if (connection.responseCode !in 200..299) return stale
                val temp = File.createTempFile("playlist", ".tmp", dir)
                try {
                    connection.inputStream.buffered().use { input ->
                        temp.outputStream().buffered().use { output ->
                            val buffer = ByteArray(32768)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val size = input.read(buffer)
                                if (size < 0) break
                                output.write(buffer, 0, size)
                            }
                        }
                    }
                    val valid = temp.useLines { lines ->
                        lines.any { it.trimStart().startsWith("#EXTINF", ignoreCase = true) }
                    }
                    if (!valid || !temp.renameTo(cache)) return stale
                    return cache
                } finally {
                    temp.delete()
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(IPTV_TAG, "Playlist $cacheName unavailable: " + e.javaClass.simpleName)
            return stale
        }
    }

    private suspend fun readPlaylist(file: File, fallback: String, asCategory: Boolean): List<IptvChannel> {
        val context = currentCoroutineContext()
        return try {
            file.useLines { lines ->
                parseLines(lines.onEach { context.ensureActive() }, fallback, asCategory)
            }
        } catch (_: IOException) {
            emptyList()
        }
    }

    companion object {
        internal fun canUseSaved(ageMs: Long, ttl: Long, forceRefresh: Boolean, allowStale: Boolean): Boolean =
            !forceRefresh && (allowStale || ageMs in 0 until ttl)

        private const val COUNTRY_TTL_MS = 12L * 60 * 60 * 1000
        private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
        private val COUNTRY_NOISE = setOf("undefined", "uncategorized", "other")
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
        ): List<IptvChannel> = parseLines(content.lineSequence(), defaultCountry, groupTitleAsCategory)

        private fun parseLines(
            lines: Sequence<String>, defaultCountry: String, groupTitleAsCategory: Boolean
        ): List<IptvChannel> {
            val result = ArrayList<IptvChannel>(2048)
            var pendingName: String? = null
            var pendingCountry: String = defaultCountry
            var pendingCategory: String = ""
            var pendingLogo: String = ""

            lines.forEach { rawLine ->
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

        private fun sortChannelGroups(
            byGroup: Map<String, List<IptvChannel>>,
            trailingLabel: String,
            displayName: (String) -> String = { it }
        ): List<IptvCountryGroup> = byGroup.entries
            .map { (key, list) ->
                IptvCountryGroup(
                    country = key,
                    channels = list.sortedWith { a, b -> FileFormatUtils.naturalCompare(a.name, b.name) }
                )
            }
            .sortedWith { a, b ->
                val an = displayName(a.country)
                val bn = displayName(b.country)
                when {
                    an == trailingLabel && bn != trailingLabel -> 1
                    bn == trailingLabel && an != trailingLabel -> -1
                    else -> FileFormatUtils.naturalCompare(an, bn)
                }
            }

        fun groupByCountry(channels: List<IptvChannel>): List<IptvCountryGroup> {
            val map = LinkedHashMap<String, MutableList<IptvChannel>>()
            for (ch in channels) map.getOrPut(ch.country) { ArrayList() }.add(ch)
            return sortChannelGroups(map, trailingLabel = "International")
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
            return if (cleaned.isBlank() || cleaned.lowercase() in COUNTRY_NOISE) "International" else cleaned
        }
    }
}
