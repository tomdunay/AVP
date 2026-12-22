package com.avp.tv.ui.iptv

import com.avp.tv.data.iptv.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.Normalizer

class ChannelSearch private constructor(private val entries: List<Entry>, val missing: Int) {
    private class Entry(val channel: IptvChannel, val country: String) {
        val name = fold(channel.name)
        val category = fold(channel.category)
    }

    constructor(groups: List<IptvCountryGroup>) : this(groups.flatMap { group ->
        val country = fold(IptvSource.displayName(group.country))
        group.channels.map { Entry(it, country) }
    }, 0)

    fun extend(groups: List<IptvCountryGroup>): ChannelSearch =
        if (groups.isEmpty()) ChannelSearch(entries, missing + 1)
        else ChannelSearch(entries + ChannelSearch(groups).entries, missing)

    suspend fun find(query: String, hidden: Set<String>, favorites: Set<String>,
        numbers: Map<String, Int> = emptyMap()): List<IptvChannel> {
        val term = fold(query)
        if (term.isBlank()) return emptyList()
        val number = term.removePrefix("#").toIntOrNull()
        val buckets = List(8) { ArrayList<IptvChannel>() }
        val context = currentCoroutineContext()
        for ((i, entry) in entries.withIndex()) {
            if (i % 256 == 0) context.ensureActive()
            val channel = entry.channel
            if (channel.streamUrl in hidden) continue
            val rank = when {
                number != null && numbers[channel.streamUrl] == number -> 0
                number != null && term.startsWith("#") -> continue
                entry.name == term -> 0
                entry.name.startsWith(term) -> 2
                term in entry.name -> 4
                term in entry.country || term in entry.category -> 6
                else -> continue
            }
            buckets[if (channel.streamUrl in favorites) rank else rank + 1].add(channel)
        }
        return buckets.asSequence().flatten().distinctBy { it.streamUrl }.toList()
    }

    private companion object {
        /** Accent-insensitive, case-insensitive matching (e.g. "Telefe" finds "Telefé"). */
        fun fold(value: String): String =
            Normalizer.normalize(value, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase()
                .trim()
    }
}

// Each provider load opens up to six connections, so this caps a search at 18.
private const val MAX_PROVIDER_LOADS = 3

// Adds each provider's channels as soon as they arrive; a slow one must not hold back the rest.
internal fun searchCatalog(
    current: IptvSource,
    groups: List<IptvCountryGroup>,
    load: suspend (IptvSource) -> Result<List<IptvCountryGroup>>
) = channelFlow {
    var index = ChannelSearch(groups)
    send(index)
    val toLoad = IptvSource.entries.filter { it != current || groups.isEmpty() }.sortedBy { it.playlists.size }
    val permits = Semaphore(MAX_PROVIDER_LOADS)
    val loaded = Channel<List<IptvCountryGroup>>(Channel.UNLIMITED)
    toLoad.forEach { source ->
        launch { loaded.send(permits.withPermit { load(source) }.getOrNull().orEmpty()) }
    }
    repeat(toLoad.size) {
        index = index.extend(loaded.receive())
        send(index)
    }
}
