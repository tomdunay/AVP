package com.avp.tv.data.prefs

import com.avp.tv.data.model.*
import org.json.JSONObject

/** Explicit allowlist. Locations, account data and the app lock stay local. */
object PortableSettings {
    fun encode(s: AppSettings) = JSONObject().apply {
        put("avpSettings", 1)
        put("scale", s.interfaceScale)
        put("contrast", s.highContrast)
        put("modern", s.modernLayout)
        put("smartSort", s.smartChannelSort)
        put("preview", s.channelPreview)
        put("lastChannel", s.startOnLastChannel)
        put("skip", s.skipIntervalSeconds)
        put("resume", s.resumeMode.name)
        put("skipIntro", s.skipIntro)
        put("next", s.autoPlayNext)
        put("view", s.defaultViewMode.name)
        put("sort", s.defaultSortOrder.name)
        put("alphabet", s.showAlphabetOverlay)
        put("grid", s.iptvChannelGridView)
        put("network", s.networkCacheMs)
        put("live", s.iptvBufferMs)
        put("adaptive", s.autoLowerBitrate)
        put("bitstream", s.showBitstreamSelector)
    }.toString(2)

    fun decode(text: String): AppSettings {
        val json = JSONObject(text)
        require(json.getInt("avpSettings") == 1)
        return AppSettings(
            interfaceScale = json.getInt("scale").also { require(it in 90..120) },
            highContrast = json.getBoolean("contrast"),
            modernLayout = json.optBoolean("modern", true),
            smartChannelSort = json.optBoolean("smartSort", true),
            channelPreview = json.optBoolean("preview", true),
            startOnLastChannel = json.optBoolean("lastChannel", false),
            skipIntervalSeconds = json.getInt("skip").also { require(it in listOf(5, 10, 15, 30, 60)) },
            resumeMode = ResumeMode.valueOf(json.getString("resume")),
            skipIntro = json.optBoolean("skipIntro", true),
            autoPlayNext = json.getBoolean("next"),
            defaultViewMode = ViewMode.valueOf(json.getString("view")),
            defaultSortOrder = SortOrder.valueOf(json.getString("sort")),
            showAlphabetOverlay = json.getBoolean("alphabet"),
            iptvChannelGridView = json.getBoolean("grid"),
            networkCacheMs = json.getInt("network").also { require(it in 500..6000) },
            iptvBufferMs = json.getInt("live").also { require(it in 500..15000) },
            autoLowerBitrate = json.getBoolean("adaptive"),
            showBitstreamSelector = json.optBoolean("bitstream", false)
        )
    }
}
