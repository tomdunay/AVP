package com.avp.tv.ui.iptv

import android.content.Context
import com.avp.tv.data.iptv.IptvChannel
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

data class ChannelLabel(val group: String, val number: Int?)

fun channelLabel(channel: IptvChannel, labels: Map<String, ChannelLabel>): String =
    labels[channel.streamUrl]?.number?.let { "$it · " + channel.name } ?: channel.name

internal fun Map<String, ChannelLabel>.assign(url: String, value: ChannelLabel): Map<String, ChannelLabel>? {
    if (value.number != null && (value.number !in 1..9999 ||
        any { (key, old) -> key != url && old.number == value.number })) return null
    return if (value.group.isBlank() && value.number == null) this - url else this + (url to value)
}

class ChannelDirectory(context: Context) {
    private val prefs = context.getSharedPreferences("channel_labels", 0)
    private val history = context.getSharedPreferences("channel_health", 0)
    private val entries = MutableStateFlow(prefs.all.mapNotNull { (url, raw) ->
        runCatching {
            val data = JSONArray(raw.toString())
            url to ChannelLabel(data.getString(0), data.optInt(1).takeIf { it > 0 })
        }.getOrNull()
    }.toMap())
    val labels = entries.asStateFlow()

    fun save(url: String, label: ChannelLabel): Boolean {
        val updated = entries.value.assign(url, label) ?: return false
        val edit = prefs.edit()
        if (url in updated) edit.putString(url, JSONArray().put(label.group).put(label.number ?: 0).toString())
        else edit.remove(url)
        edit.apply()
        entries.value = updated
        return true
    }

    private fun key(url: String) = android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(url.toByteArray()), android.util.Base64.NO_WRAP)

    // Positive timestamps are successful checks, negative timestamps are failures.
    fun checks(url: String) = history.getString(key(url), "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    @Synchronized fun record(alive: Set<String>, failed: Set<String>, now: Long) {
        val edit = history.edit()
        for (url in alive + failed) {
            val samples = listOf(if (url in failed) -now else now) + checks(url).take(4)
            edit.putString(key(url), samples.joinToString(","))
        }
        edit.apply()
    }
}
