package com.avp.tv

import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.player.FrameRateMatcher
import com.avp.tv.ui.PlaybackPolicy
import com.avp.tv.ui.iptv.ChannelSearch
import com.avp.tv.data.iptv.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.last
import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun keepCompatibleDisplayModes() {
        assertTrue(FrameRateMatcher.matchesRefreshRate(60f, 29.97f))
        assertTrue(FrameRateMatcher.matchesRefreshRate(60f, 59.94f))
        assertTrue(FrameRateMatcher.matchesRefreshRate(120f, 23.976f))
        assertFalse(FrameRateMatcher.matchesRefreshRate(60f, 24f))
        assertFalse(FrameRateMatcher.matchesRefreshRate(50f, 0f))
    }

    @Test fun decoderOverrides() {
        val fire = com.avp.tv.player.DevicePlaybackProfile(false, true)
        val old = com.avp.tv.player.DevicePlaybackProfile(true, false)
        assertTrue(fire.disableDirectRendering(HwDecodingMode.AUTO))
        assertFalse(fire.disableDirectRendering(HwDecodingMode.FULL))
        assertTrue(fire.disableDirectRendering(HwDecodingMode.FULL, filters = true))
        assertTrue(old.disableDirectRendering(HwDecodingMode.FULL))
        assertEquals(3000, old.liveCache(800))
        assertEquals(5000, old.networkCache(5000))
    }

    @Test fun settingsExportOnlyIncludesPortableOptions() {
        val codec = com.avp.tv.data.prefs.PortableSettings
        val settings = com.avp.tv.data.prefs.AppSettings(appPassword = "excluded", highContrast = true,
            customIptvUrls = setOf("excluded"), skipIntervalSeconds = 30)
        val raw = codec.encode(settings)
        assertFalse(raw.contains("excluded"))
        val copy = codec.decode(raw)
        assertTrue(copy.highContrast)
        assertEquals(30, copy.skipIntervalSeconds)
        assertTrue(runCatching { codec.decode(org.json.JSONObject(raw).put("scale", 500).toString()) }.isFailure)
    }

    @Test fun episodeFormats() {
        val episodes = com.avp.tv.ui.browser.Episodes
        assertEquals("Show Name S01 E04-E05", episodes.parse("Show.Name.S01E04-E05.mkv", "")?.label)
        assertEquals("Show S01 E04", episodes.parse("Show - 1x04.mp4", "")?.label)
        assertEquals("Show S01 E04", episodes.parse("Episode 04.mkv", "Show/Season 01")?.label)
        assertNull(episodes.parse("Movie 1920x1080.mp4", ""))
    }

    @Test fun completionBoundary() {
        assertFalse(PlaybackPolicy.completed(91, 100))
        assertTrue(PlaybackPolicy.completed(93, 100))
        assertFalse(PlaybackPolicy.completed(10, 0))
    }

    @Test fun resumeEligibility() {
        assertEquals(0L, PlaybackPolicy.resume(ResumeMode.OFF, 8000, false))
        assertEquals(0L, PlaybackPolicy.resume(ResumeMode.AUTO, 8000, true))
        assertEquals(0L, PlaybackPolicy.resume(ResumeMode.AUTO, 5000, false))
        assertEquals(8000L, PlaybackPolicy.resume(ResumeMode.ASK, 8000, false))
    }

    @Test fun searchesEverySourceEvenIfOneIsUnavailable() = runBlocking {
        val loaded = mutableSetOf<IptvSource>()
        fun groups(name: String) = listOf(IptvCountryGroup(name, listOf(
            IptvChannel("same-id", "Local Sports", name, name),
            IptvChannel("other", "Sports Plus", "shared", name)
        )))
        val catalog = com.avp.tv.ui.iptv.searchCatalog(IptvSource.XUMO, groups("current")) { source ->
            assertTrue(loaded.add(source))
            if (source == IptvSource.LG) Result.failure(Exception("offline"))
            else Result.success(groups(source.name))
        }.last()
        assertEquals(IptvSource.entries.toSet() - IptvSource.XUMO, loaded)
        assertEquals(1, catalog.missing)
        val urls = catalog.find(" pOrT ", setOf("current"), emptySet()).map { it.streamUrl }
        assertEquals((loaded - IptvSource.LG).map { it.name }.toSet() + "shared", urls.toSet())
        assertEquals(1, urls.count { it == "shared" })
    }

    @Test fun searchRanksAndDoesNotTruncate() = runBlocking {
        val channels = (1..150).map { IptvChannel("id$it", "News $it", "url$it", "US") } +
            IptvChannel("exact", "NEWS", "exact", "US")
        val index = ChannelSearch(listOf(IptvCountryGroup("US", channels)))
        val results = index.find("news", setOf("url1"), setOf("url50"))
        assertEquals(150, results.size)
        assertEquals(listOf("exact", "url50", "url2"), results.take(3).map { it.streamUrl })
    }
}
