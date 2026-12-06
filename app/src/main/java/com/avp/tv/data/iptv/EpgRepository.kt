package com.avp.tv.data.iptv

import android.content.Context
import android.util.Log
import android.util.Xml
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

private const val EPG_TAG = "AVP_EPG"

@Immutable
data class EpgProgram(
    val channelId: String,
    val title: String,
    val startMs: Long,
    val stopMs: Long
)

@Immutable
data class ChannelNowNext(
    val now: EpgProgram? = null,
    val next: EpgProgram? = null
)

/**
 * Lightweight streaming XMLTV (.xml / .xml.gz) EPG loader with disk caching.
 * Keeps only programs within [now - 2h, now + 8h] so memory stays minimal on TV devices.
 */
class EpgRepository(private val context: Context) {

    private val cacheDir: File by lazy {
        File(context.cacheDir, "iptv_epg").apply { mkdirs() }
    }

    // Keyed by normalized channel id or lowercase channel name
    private val programsByKey = ConcurrentHashMap<String, MutableList<EpgProgram>>()
    private val loadedSources = ConcurrentHashMap.newKeySet<String>()

    /**
     * Lightweight public per-country XMLTV feeds (gzipped, ~1-3 MB each),
     * loaded lazily only when the user opens that country.
     */
    private val countryEpgUrls: Map<String, String> = mapOf(
        "United States" to "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz",
        "Canada" to "https://epgshare01.online/epgshare01/epg_ripper_CA1.xml.gz",
        "United Kingdom" to "https://epgshare01.online/epgshare01/epg_ripper_UK1.xml.gz",
        "Australia" to "https://epgshare01.online/epgshare01/epg_ripper_AU1.xml.gz",
        "Germany" to "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz",
        "France" to "https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz",
        "Spain" to "https://epgshare01.online/epgshare01/epg_ripper_ES1.xml.gz",
        "Italy" to "https://epgshare01.online/epgshare01/epg_ripper_IT1.xml.gz",
        "Mexico" to "https://epgshare01.online/epgshare01/epg_ripper_MX1.xml.gz",
        "Brazil" to "https://epgshare01.online/epgshare01/epg_ripper_BR1.xml.gz"
    )

    suspend fun loadEpgForCountry(
        country: String,
        extraUrls: Set<String> = emptySet(),
        forceRefresh: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val urls = LinkedHashSet<String>()
        countryEpgUrls[country]?.let { urls.add(it) }
        urls.addAll(extraUrls.filter { it.isNotBlank() })
        if (urls.isEmpty()) return@withContext false

        var loadedAny = false
        for (url in urls) {
            if (!forceRefresh && url in loadedSources) {
                loadedAny = true
                continue
            }
            val file = fetchOrReadCache(url, forceRefresh) ?: continue
            runCatching {
                file.inputStream().use { raw ->
                    val stream: InputStream = if (url.endsWith(".gz", ignoreCase = true) || isGzipFile(file)) {
                        GZIPInputStream(raw)
                    } else {
                        raw
                    }
                    stream.use { parseXmlTvStream(it) }
                }
                loadedSources.add(url)
                loadedAny = true
            }.onFailure {
                Log.w(EPG_TAG, "Failed parsing EPG $url: ${it.message}")
            }
        }
        loadedAny
    }

    fun getNowNext(channel: IptvChannel, nowMs: Long = System.currentTimeMillis()): ChannelNowNext? {
        val list = findProgramsForChannel(channel) ?: return null
        if (list.isEmpty()) return null

        var current: EpgProgram? = null
        var next: EpgProgram? = null
        for (prog in list) {
            if (prog.startMs <= nowMs && prog.stopMs > nowMs) {
                current = prog
            } else if (prog.startMs >= nowMs) {
                if (next == null || prog.startMs < next.startMs) {
                    next = prog
                }
            }
        }
        return if (current != null || next != null) ChannelNowNext(now = current, next = next) else null
    }

    fun buildNowNextMap(channels: List<IptvChannel>, nowMs: Long = System.currentTimeMillis()): Map<String, ChannelNowNext> {
        if (programsByKey.isEmpty()) return emptyMap()
        val result = HashMap<String, ChannelNowNext>(channels.size)
        for (ch in channels) {
            getNowNext(ch, nowMs)?.let { result[ch.streamUrl] = it }
        }
        return result
    }

    private fun findProgramsForChannel(channel: IptvChannel): List<EpgProgram>? {
        if (channel.tvgId.isNotBlank()) {
            programsByKey[normalizeKey(channel.tvgId)]?.let { return it }
            // Also try prefix before '@' (e.g. "CNN.us@SD" -> "cnn.us")
            val baseId = channel.tvgId.substringBefore('@')
            if (baseId.isNotBlank()) {
                programsByKey[normalizeKey(baseId)]?.let { return it }
            }
        }
        val normName = normalizeKey(channel.name)
        if (normName.isNotBlank()) {
            programsByKey[normName]?.let { return it }
        }
        return null
    }

    private fun fetchOrReadCache(urlString: String, forceRefresh: Boolean): File? {
        val ext = if (urlString.endsWith(".gz", ignoreCase = true)) ".xml.gz" else ".xml"
        val cacheFile = File(cacheDir, "epg_${urlString.hashCode()}$ext")
        val maxAgeMs = 6L * 60L * 60L * 1000L // 6 hours
        if (!forceRefresh && cacheFile.exists() && cacheFile.length() > 128L &&
            (System.currentTimeMillis() - cacheFile.lastModified()) < maxAgeMs
        ) {
            return cacheFile
        }

        val downloaded = runCatching {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AVP-TV/1.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val tmp = File(cacheDir, "${cacheFile.name}.tmp")
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { out -> input.copyTo(out) }
                    }
                    if (tmp.length() > 64L) {
                        tmp.renameTo(cacheFile)
                        cacheFile
                    } else {
                        tmp.delete()
                        null
                    }
                } else {
                    Log.w(EPG_TAG, "HTTP ${conn.responseCode} fetching EPG $urlString")
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            Log.w(EPG_TAG, "Failed downloading EPG $urlString: ${it.message}")
        }.getOrNull()

        return downloaded ?: cacheFile.takeIf { it.exists() && it.length() > 128L }
    }

    private fun isGzipFile(file: File): Boolean {
        return runCatching {
            file.inputStream().use { inp ->
                val b1 = inp.read()
                val b2 = inp.read()
                b1 == 0x1f && b2 == 0x8b
            }
        }.getOrDefault(false)
    }

    private fun parseXmlTvStream(input: InputStream) {
        val nowMs = System.currentTimeMillis()
        val windowStart = nowMs - 2L * 60L * 60L * 1000L
        val windowEnd = nowMs + 8L * 60L * 60L * 1000L

        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(input, null)
        }

        // Map XMLTV channel id -> display names so we can match by name too
        val channelNames = HashMap<String, MutableList<String>>()
        var currentChannelDefId: String? = null
        var inProgramme = false
        var progChannelId = ""
        var progStartMs = 0L
        var progStopMs = 0L
        var progTitle = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "channel" -> {
                            currentChannelDefId = parser.getAttributeValue(null, "id")
                        }
                        "display-name" -> {
                            val chId = currentChannelDefId
                            if (!chId.isNullOrBlank()) {
                                val text = runCatching { parser.nextText().trim() }.getOrDefault("")
                                if (text.isNotBlank()) {
                                    channelNames.getOrPut(chId) { ArrayList(2) }.add(text)
                                }
                            }
                        }
                        "programme" -> {
                            val chId = parser.getAttributeValue(null, "channel").orEmpty()
                            val startRaw = parser.getAttributeValue(null, "start").orEmpty()
                            val stopRaw = parser.getAttributeValue(null, "stop").orEmpty()
                            val start = parseXmlTvTime(startRaw)
                            val stop = parseXmlTvTime(stopRaw)
                            if (chId.isNotBlank() && start > 0L && stop > windowStart && start < windowEnd) {
                                inProgramme = true
                                progChannelId = chId
                                progStartMs = start
                                progStopMs = if (stop > start) stop else start + 3_600_000L
                                progTitle = ""
                            }
                        }
                        "title" -> {
                            if (inProgramme && progTitle.isBlank()) {
                                progTitle = runCatching { parser.nextText().trim() }.getOrDefault("")
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "channel" -> currentChannelDefId = null
                        "programme" -> {
                            if (inProgramme && progTitle.isNotBlank()) {
                                val program = EpgProgram(
                                    channelId = progChannelId,
                                    title = progTitle,
                                    startMs = progStartMs,
                                    stopMs = progStopMs
                                )
                                addProgram(normalizeKey(progChannelId), program)
                                channelNames[progChannelId]?.forEach { displayName ->
                                    addProgram(normalizeKey(displayName), program)
                                }
                            }
                            inProgramme = false
                        }
                    }
                }
            }
            eventType = parser.next()
        }
    }

    private fun addProgram(key: String, program: EpgProgram) {
        if (key.isBlank()) return
        val list = programsByKey.getOrPut(key) { ArrayList(8) }
        synchronized(list) {
            if (list.none { it.startMs == program.startMs && it.title == program.title }) {
                list.add(program)
            }
        }
    }

    companion object {
        private val XMLTV_FMT_WITH_TZ = ThreadLocal.withInitial {
            SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
        }
        private val XMLTV_FMT_NO_TZ = ThreadLocal.withInitial {
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }

        fun parseXmlTvTime(raw: String): Long {
            val cleaned = raw.trim()
            if (cleaned.length < 14) return 0L
            return runCatching {
                if (cleaned.contains('+') || cleaned.contains('-')) {
                    XMLTV_FMT_WITH_TZ.get()?.parse(cleaned)?.time ?: 0L
                } else {
                    XMLTV_FMT_NO_TZ.get()?.parse(cleaned.substring(0, 14))?.time ?: 0L
                }
            }.getOrDefault(0L)
        }

        fun normalizeKey(raw: String): String {
            return raw.lowercase(Locale.US)
                .replace(Regex("""\s*\(\d+p\)|\s*\[.*?\]|\s+hd$|\s+sd$|\s+fhd$"""), "")
                .replace(Regex("""[^a-z0-9.]"""), "")
        }
    }
}
