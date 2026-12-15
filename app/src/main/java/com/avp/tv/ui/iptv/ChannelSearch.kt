package com.avp.tv.ui.iptv

import com.avp.tv.data.iptv.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class ChannelSearch private constructor(private val entries: List<Entry>, val missing: Int) {
    private class Entry(val channel: IptvChannel, val country: String) {
        val name = channel.name.lowercase()
        val category = channel.category.lowercase()
    }

    constructor(groups: List<IptvCountryGroup>) : this(groups.flatMap { group ->
        val country = IptvSource.displayName(group.country).lowercase()
        group.channels.map { Entry(it, country) }
    }, 0)

    fun extend(groups: List<IptvCountryGroup>): ChannelSearch =
        if (groups.isEmpty()) ChannelSearch(entries, missing + 1)
        else ChannelSearch(entries + ChannelSearch(groups).entries, missing)

    suspend fun find(query: String, hidden: Set<String>, favorites: Set<String>): List<IptvChannel> {
        val term = query.trim().lowercase()
        val buckets = List(8) { ArrayList<IptvChannel>() }
        val context = currentCoroutineContext()
        for ((i, entry) in entries.withIndex()) {
            if (i % 256 == 0) context.ensureActive()
            val channel = entry.channel
            if (channel.streamUrl in hidden) continue
            val rank = when {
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
}

// Keep provider downloads independent of each keystroke. Each repository load already
// fetches up to six playlists concurrently, so process one provider at a time.
internal fun searchCatalog(
    current: IptvSource,
    groups: List<IptvCountryGroup>,
    load: suspend (IptvSource) -> Result<List<IptvCountryGroup>>
) = kotlinx.coroutines.flow.flow {
    var index = ChannelSearch(groups)
    emit(index)
    for (source in IptvSource.entries.sortedBy { it.playlists.size }) {
        if (source == current && groups.isNotEmpty()) continue
        currentCoroutineContext().ensureActive()
        index = index.extend(load(source).getOrNull().orEmpty())
        emit(index)
    }
}
