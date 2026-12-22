package com.avp.tv

import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.player.ChannelSurf
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.PortableSettings
import com.avp.tv.player.ChannelSurf.Banner
import com.avp.tv.player.formatBitrate
import com.avp.tv.player.formatBitrateMbps
import com.avp.tv.player.formatGuideNumber
import com.avp.tv.player.guideInitialScrollIndex
import com.avp.tv.player.parseHlsVariants
import com.avp.tv.player.arrowsSurf
import com.avp.tv.player.canSurf
import com.avp.tv.player.findChannel
import com.avp.tv.ui.PlaybackSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelSurfTest {
    private fun channels(count: Int, suffix: String = "") = (1..count).map {
        NetworkFileItem.video("http://tv/$it$suffix", "Channel $it", "US", NetworkProtocol.HTTP)
    }
    private val opened = mutableListOf<Int>()
    private fun TestScope.surf(count: Int = 5, start: Int = 0) = ChannelSurf(this).apply {
        playlist = channels(count)
        current = start
        tune = { opened.add(it); current = it; true }
    }

    @Test fun quickPressesOpenOnlyTheLastChannel() = runTest {
        val surf = surf()
        repeat(3) { surf.step(1); advanceTimeBy(200) }
        assertEquals(Banner.Channel(3), surf.banner)
        assertTrue(opened.isEmpty())
        advanceTimeBy(400)
        assertEquals(listOf(3), opened)
        assertTrue(surf.consumeTuned("http://tv/4"))
        assertFalse(surf.consumeTuned("http://tv/4"))
        advanceTimeBy(3000)
        assertNull(surf.banner)
    }

    @Test fun wrapsAtBothEnds() = runTest {
        val surf = surf()
        surf.step(-1); advanceTimeBy(500)
        surf.step(1); advanceTimeBy(500)
        assertEquals(listOf(4, 0), opened)
    }

    @Test fun returningToTheSameChannelDoesNotReopenIt() = runTest {
        val surf = surf(start = 2)
        surf.step(1); surf.step(-1); advanceTimeBy(5000)
        assertTrue(opened.isEmpty())
    }

    @Test fun typedNumberOpensAfterAPauseOrOk() = runTest {
        val surf = surf(count = 20)
        surf.digit(1); surf.digit(2)
        assertEquals(Banner.Typing("12", 11), surf.banner)
        advanceTimeBy(1900)
        surf.digit(7)
        assertTrue(surf.confirm())
        assertEquals(listOf(11, 6), opened)
        assertFalse(surf.confirm())
    }

    @Test fun unknownNumberKeepsTheChannel() = runTest {
        val surf = surf()
        surf.digit(9); advanceTimeBy(1900)
        assertEquals(Banner.Missing("9"), surf.banner)
        surf.digit(0); surf.confirm()
        assertEquals(Banner.Missing("0"), surf.banner)
        assertTrue(opened.isEmpty())
    }

    @Test fun backCancelsBeforeTheChannelOpens() = runTest {
        val surf = surf()
        surf.step(1)
        assertTrue(surf.cancel())
        advanceTimeBy(5000)
        assertTrue(opened.isEmpty())
        assertFalse(surf.cancel())
    }

    @Test fun assignedNumberWinsOverPosition() {
        val list = channels(5)
        assertEquals(4, findChannel(2, list, mapOf("http://tv/5" to 2)))
        assertEquals(1, findChannel(2, list, mapOf("http://elsewhere" to 2)))
        assertNull(findChannel(6, list, emptyMap()))
    }

    @Test fun arrowsKeepSeekingInMovies() {
        fun session(list: List<NetworkFileItem>, live: Boolean = true) =
            PlaybackSession(list[0], list, 0, emptyList(), 0, null, "", isIptv = live)
        assertTrue(arrowsSurf(session(channels(2, ".m3u8?type=.mp4"))))
        assertFalse(arrowsSurf(session(channels(2, ".MKV?token=1"))))
        assertTrue(canSurf(session(channels(2, ".mkv"))))
        assertFalse(canSurf(session(channels(1))))
        assertFalse(canSurf(session(channels(2), live = false)))
    }

    @Test fun guideInitialScrollAndNumberFormatting() {
        assertEquals(0, guideInitialScrollIndex(-1, 10))
        assertEquals(0, guideInitialScrollIndex(1, 10))
        assertEquals(3, guideInitialScrollIndex(5, 10))
        assertEquals(0, guideInitialScrollIndex(0, 0))

        assertEquals("01", formatGuideNumber(0, "http://tv/1", emptyMap()))
        assertEquals("07", formatGuideNumber(0, "http://tv/1", mapOf("http://tv/1" to 7)))
        assertEquals("105", formatGuideNumber(104, "http://tv/105", emptyMap()))
    }

    @Test fun parseHlsVariantsResolvesAndSortsHighestFirst() {
        val master = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=200000,URI="iframes.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5400000,AVERAGE-BANDWIDTH=5000000,RESOLUTION=1920x1080,FRAME-RATE=59.940
            https://cdn.example.com/high.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=850000,RESOLUTION=640x360
            lowest.m3u8
        """.trimIndent()

        val variants = parseHlsVariants("https://tv.example.com/live/master.m3u8", master)
        assertEquals(3, variants.size)
        assertEquals("https://cdn.example.com/high.m3u8", variants[0].url)
        assertEquals("1080p60 · 5.0 Mbps", variants[0].label)
        assertEquals("https://tv.example.com/live/low/index.m3u8", variants[1].url)
        assertEquals("480p · 1.2 Mbps", variants[1].label)
        assertEquals("https://tv.example.com/live/lowest.m3u8", variants[2].url)
        assertEquals("360p · 850 kbps", variants[2].label)

        assertEquals("3.5 Mbps", formatBitrate(3_500_000L))
        assertEquals("640 kbps", formatBitrate(640_000L))
        assertEquals("2.4 Mbps", formatBitrateMbps(2.4f))
        assertEquals("750 kbps", formatBitrateMbps(0.75f))
    }

    @Test fun bitstreamSettingDefaultsOffAndRoundTrips() {
        assertFalse(AppSettings().showBitstreamSelector)
        val encoded = PortableSettings.encode(AppSettings(showBitstreamSelector = true))
        assertTrue(PortableSettings.decode(encoded).showBitstreamSelector)
        val legacy = org.json.JSONObject(encoded).apply { remove("bitstream") }.toString()
        assertFalse(PortableSettings.decode(legacy).showBitstreamSelector)
    }
}
