package com.avp.tv.ui.iptv

import android.content.Context
import com.avp.tv.data.iptv.IptvChannel
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

fun channelLabel(channel: IptvChannel, numbers: Map<String, Int>): String =
    numbers[channel.streamUrl]?.let { "$it · " + channel.name } ?: channel.name

/** Null when the number is out of range or already used by another channel. */
internal fun Map<String, Int>.assign(url: String, number: Int?): Map<String, Int>? {
    if (number == null) return this - url
    if (number !in 1..9999 || any { (key, used) -> key != url && used == number }) return null
    return this + (url to number)
}

class ChannelDirectory(context: Context) {
    private val prefs = context.getSharedPreferences("channel_labels", 0)
    private val history = context.getSharedPreferences("channel_health", 0)
    private val entries = MutableStateFlow(prefs.all.mapNotNull { (url, raw) ->
        runCatching {
            // Stored as [group, number]; groups were removed, so the first value is ignored.
            JSONArray(raw.toString()).optInt(1).takeIf { it > 0 }?.let { url to it }
        }.getOrNull()
    }.toMap())
    val numbers = entries.asStateFlow()

    fun save(url: String, number: Int?): Boolean {
        val updated = entries.value.assign(url, number) ?: return false
        val edit = prefs.edit()
        if (number != null) edit.putString(url, JSONArray().put("").put(number).toString())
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
