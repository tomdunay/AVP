package com.avp.tv.player

import android.content.Context
import java.util.UUID

/** Per-device choices. Never persist the source URL as a settings key. Called on the VLC worker. */
internal class TrackPreferences(context: Context) {
    private val store by lazy { context.getSharedPreferences("media_tracks", Context.MODE_PRIVATE) }

    private fun key(uri: String) = UUID.nameUUIDFromBytes(uri.toByteArray()).toString()

    fun read(uri: String): Choices {
        val parts = store.getString(key(uri), null)?.split('|').orEmpty()
        return Choices(parts.getOrNull(0)?.toIntOrNull(), parts.getOrNull(1)?.toIntOrNull(),
            parts.getOrNull(2)?.toLongOrNull() ?: 0L, parts.getOrNull(3)?.toLongOrNull() ?: 0L)
    }

    @Synchronized
    fun update(uri: String, change: (Choices) -> Choices) {
        val value = change(read(uri))
        val id = key(uri)
        val editor = store.edit()
        if (!store.contains(id) && store.all.size >= 512) {
            store.all.minByOrNull { it.value.toString().substringAfterLast('|').toLongOrNull() ?: 0L }
                ?.let { editor.remove(it.key) }
        }
        val fields = listOf(value.audio, value.subtitle, value.audioMs, value.subtitleMs, System.currentTimeMillis())
        editor.putString(id, fields.joinToString("|") { it?.toString().orEmpty() }).apply()
    }

    data class Choices(val audio: Int?, val subtitle: Int?, val audioMs: Long, val subtitleMs: Long)
}
