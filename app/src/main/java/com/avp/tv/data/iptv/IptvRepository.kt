package com.avp.tv.data.iptv

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import com.avp.tv.data.model.FileFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val logoUrl: String = "",
    val tvgId: String = ""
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

    @Volatile
    private var memoryCache: List<IptvCountryGroup>? = null

    @Volatile
    var lastUpdatedMs: Long = 0L
        private set

    fun isCacheStale(maxAgeMs: Long = 12L * 60L * 60L * 1000L): Boolean {
        val newestFile = cacheDir.listFiles()?.maxOfOrNull { it.lastModified() } ?: 0L
        if (newestFile == 0L) return true
        lastUpdatedMs = newestFile
        return (System.currentTimeMillis() - newestFile) >= maxAgeMs
    }

    suspend fun loadCountryGroups(
        customUrls: Set<String> = emptySet(),
        forceRefresh: Boolean = false
    ): Result<List<IptvCountryGroup>> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            memoryCache?.let { return@withContext Result.success(it) }
        }

        runCatching {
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
                error("Unable to download IPTV playlists. Check your TV's internet connection.")
            }

            val grouped = groupByCountry(allChannels)
            memoryCache = grouped
            lastUpdatedMs = cacheDir.listFiles()?.maxOfOrNull { it.lastModified() } ?: System.currentTimeMillis()
            grouped
        }
    }

    fun clearMemoryCache() {
        memoryCache = null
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
        private val TVG_ID_REGEX = Regex("""tvg-id="([^"]*)"""")

        fun parseM3u(content: String, defaultCountry: String = "International"): List<IptvChannel> {
            val result = ArrayList<IptvChannel>(1024)
            var pendingName: String? = null
            var pendingCountry: String = defaultCountry
            var pendingCategory: String = ""
            var pendingLogo: String = ""
            var pendingTvgId: String = ""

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
                    pendingTvgId = TVG_ID_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()

                    val primaryGroup = rawGroup.substringBefore(';').trim()
                    val secondaryGroup = if (rawGroup.contains(';')) rawGroup.substringAfter(';').trim() else ""

                    pendingCountry = normalizeCountryName(
                        when {
                            primaryGroup.isNotBlank() -> primaryGroup
                            rawCountryAttr.isNotBlank() -> rawCountryAttr
                            else -> defaultCountry
                        }
                    )
                    pendingCategory = secondaryGroup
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
                                logoUrl = pendingLogo,
                                tvgId = pendingTvgId
                            )
                        )
                    }
                    pendingName = null
                    pendingCountry = defaultCountry
                    pendingCategory = ""
                    pendingLogo = ""
                    pendingTvgId = ""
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
