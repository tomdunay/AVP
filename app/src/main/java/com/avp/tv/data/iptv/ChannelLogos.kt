package com.avp.tv.data.iptv

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Remembers the logo address of the user's own channels, which are stored without one. */
class ChannelLogos(context: Context, private val load: suspend (IptvSource) -> Result<List<IptvCountryGroup>>) {
    private val prefs = context.getSharedPreferences("channel_logos", Context.MODE_PRIVATE)
    private val _byUrl = MutableStateFlow(emptyMap<String, String>())
    val byUrl: StateFlow<Map<String, String>> = _byUrl.asStateFlow()
    private val lock = Mutex()
    private var restored = false

    /** Channels without a logo are looked up once per run, not on every visit to the page. */
    private val tried = HashSet<String>()

    /** Finds the logos of [channels], given as stream address to country or group name. */
    suspend fun learn(channels: Map<String, String>) = withContext(Dispatchers.Default) {
        lock.withLock {
            if (!restored) {
                val saved = prefs.all.mapNotNull { (url, logo) -> (logo as? String)?.let { url to it } }.toMap()
                _byUrl.update { saved + it }
                restored = true
            }
            val missing = channels.filterKeys { it !in _byUrl.value && it !in tried }
            for ((source, wanted) in missing.entries.groupBy { IptvSource.forGroupKey(it.value) }) {
                // Without the list, for example while offline, try again on the next visit.
                val groups = load(source).getOrNull() ?: continue
                val urls = wanted.mapTo(HashSet()) { it.key }
                remember(findLogos(groups, urls))
                tried += urls
            }
        }
    }

    fun remember(found: Map<String, String>) {
        val new = found.filter { it.value.isNotBlank() && _byUrl.value[it.key] != it.value }
        if (new.isEmpty()) return
        _byUrl.update { it + new }
        prefs.edit { new.forEach { (url, logo) -> putString(url, logo) } }
    }
}

internal fun findLogos(groups: List<IptvCountryGroup>, urls: Set<String>): Map<String, String> =
    groups.asSequence().flatMap { it.channels }.filter { it.logoUrl.isNotBlank() && it.streamUrl in urls }
        .associate { it.streamUrl to it.logoUrl }
