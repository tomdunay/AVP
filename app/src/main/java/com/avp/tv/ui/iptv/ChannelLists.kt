package com.avp.tv.ui.iptv

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.ui.PlaybackSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

internal data class ChannelLists(
    val lists: Map<String, List<NetworkFileItem>> = emptyMap(),
    val active: String? = null
) {
    fun create(name: String): ChannelLists {
        val key = name.trim()
        if (key.isEmpty() || lists.keys.any { it.equals(key, true) }) return this
        return copy(lists = lists + (key to emptyList()))
    }

    fun rename(name: String, newName: String): ChannelLists {
        val key = newName.trim()
        if (name !in lists || key.isEmpty() || key == name ||
            lists.keys.any { it != name && it.equals(key, ignoreCase = true) }) return this
        return copy(
            lists = lists.mapKeys { (old, _) -> if (old == name) key else old },
            active = if (active == name) key else active
        )
    }

    fun delete(name: String) = copy(lists = lists - name, active = active?.takeUnless { it == name })

    fun toggle(name: String) = when {
        active == name -> copy(active = null)
        lists[name].isNullOrEmpty() -> this
        else -> copy(active = name)
    }

    fun add(name: String, item: NetworkFileItem): ChannelLists {
        val items = lists[name] ?: return this
        if (items.any { it.fullUri == item.fullUri }) return this
        return copy(lists = lists + (name to items + item))
    }

    fun toggleMembership(name: String, channel: NetworkFileItem): ChannelLists =
        if (lists[name]?.any { it.fullUri == channel.fullUri } == true) remove(name, channel.fullUri)
        else add(name, channel)

    fun remove(name: String, uri: String): ChannelLists {
        val items = lists[name]?.filterNot { it.fullUri == uri } ?: return this
        return copy(lists = lists + (name to items), active = active?.takeUnless { it == name && items.isEmpty() })
    }

    fun move(name: String, uri: String, delta: Int): ChannelLists {
        val items = lists[name]?.toMutableList() ?: return this
        val from = items.indexOfFirst { it.fullUri == uri }
        if (from < 0 || from + delta !in items.indices) return this
        items.add(from + delta, items.removeAt(from))
        return copy(lists = lists + (name to items))
    }

    // Keep the source playlist intact so disabling the list in PiP restores it immediately.
    fun forPlayback(session: PlaybackSession): PlaybackSession {
        if (!session.isIptv) return session
        val items = lists[active] ?: return session
        return session.copy(
            playlist = items,
            currentIndex = items.indexOfFirst { it.fullUri == session.currentItem.fullUri },
            previousChannelItem = session.previousChannelItem?.takeIf { last -> items.any { it.fullUri == last.fullUri } },
            channelListName = active
        )
    }

    fun encode(): String = JSONObject().apply {
        put("active", active)
        put("lists", JSONArray().apply {
            lists.forEach { (name, items) ->
                put(JSONObject().put("name", name).put("channels", JSONArray().apply {
                    items.forEach { put(JSONArray().put(it.fullUri).put(it.name).put(it.path).put(it.channelLogoUrl)) }
                }))
            }
        })
    }.toString()

    companion object {
        fun decode(value: String?): ChannelLists {
            if (value == null) return ChannelLists()
            val root = JSONObject(value)
            val groups = root.getJSONArray("lists")
            val lists = buildMap {
                for (i in 0 until groups.length()) {
                    val group = groups.getJSONObject(i)
                    val items = group.getJSONArray("channels")
                    put(group.getString("name"), List(items.length()) { j ->
                        val item = items.getJSONArray(j)
                        NetworkFileItem.video(item.getString(0), item.getString(1), item.getString(2), NetworkProtocol.HTTP,
                            channelLogoUrl = item.optString(3, ""))
                    })
                }
            }
            return ChannelLists(lists, root.optString("active").takeIf { !lists[it].isNullOrEmpty() })
        }
    }
}

private val Context.channelListsStore by preferencesDataStore("iptv_channel_lists")

internal class ChannelListStore(context: Context) {
    private val store = context.channelListsStore
    private val key = stringPreferencesKey("lists")
    val data = store.data.map { ChannelLists.decode(it[key]) }.flowOn(Dispatchers.IO)

    suspend fun update(change: (ChannelLists) -> ChannelLists) {
        store.edit { prefs -> prefs[key] = change(ChannelLists.decode(prefs[key])).encode() }
    }
}
