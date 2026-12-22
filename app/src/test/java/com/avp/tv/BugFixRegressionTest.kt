package com.avp.tv

import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.network.SmbBrowser
import com.avp.tv.player.AdaptiveQualityTier
import com.avp.tv.player.BarVerdict
import com.avp.tv.player.analyzePixelsBlackBars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BugFixRegressionTest {

    @Test
    fun parseM3u_preservesCommasInChannelTitle() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://example.com/logo.png" group-title="News",ABC 7, New York
            https://example.com/abc7.m3u8
        """.trimIndent()

        val channels = IptvRepository.parseM3u(m3u)
        assertEquals(1, channels.size)
        assertEquals("ABC 7, New York", channels[0].name)
        assertEquals("https://example.com/abc7.m3u8", channels[0].streamUrl)
    }

    @Test
    fun buildVlcUri_preservesHttpsAndBracketsIpv6() {
        val httpsByPrefix = NetworkServer(
            name = "WebDAV",
            protocol = NetworkProtocol.WEBDAV,
            host = "https://media.example.com",
            port = 443
        )
        assertEquals("https://media.example.com/movies", FileFormatUtils.buildVlcUri(httpsByPrefix, "movies"))

        val httpsByPort = NetworkServer(
            name = "HTTP",
            protocol = NetworkProtocol.HTTP,
            host = "media.example.com",
            port = 443
        )
        assertEquals("https://media.example.com/video.mkv", FileFormatUtils.buildVlcUri(httpsByPort, "video.mkv"))

        val ipv6Server = NetworkServer(
            name = "IPv6 NAS",
            protocol = NetworkProtocol.SMB,
            host = "2001:db8::1",
            port = 445,
            shareName = "Media"
        )
        assertEquals("smb://[2001:db8::1]/Media/clip.mp4", FileFormatUtils.buildVlcUri(ipv6Server, "clip.mp4"))
    }

    @Test
    fun resolveShareAndPath_handlesSubpathInShareNameAndBackslashes() {
        val smb = SmbBrowser()
        val withSubpath = NetworkServer(
            name = "NAS",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.10",
            shareName = "Media/Movies"
        )
        assertEquals("Media" to "Movies/Action", smb.resolveShareAndPath(withSubpath, "Action"))

        val withBackslashes = NetworkServer(
            name = "NAS",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.10",
            shareName = ""
        )
        assertEquals("USB_Storage" to "Shows/Season 1", smb.resolveShareAndPath(withBackslashes, "USB_Storage\\Shows\\Season 1"))
    }

    @Test
    fun naturalCompare_handlesNumbersLeadingZerosAndHugeIntegers() {
        assertTrue(FileFormatUtils.naturalCompare("Episode 2", "Episode 10") < 0)
        assertEquals(0, FileFormatUtils.naturalCompare("file01.mkv", "file1.mkv"))
        assertEquals(0, FileFormatUtils.naturalCompare("00", "0"))
        assertTrue(FileFormatUtils.naturalCompare("99999999999999999999", "100000000000000000000") < 0)
    }

    @Test
    fun parseM3u_handlesUppercaseAttrsAndCamelCaseAlphanumericCategories() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 GROUP-TITLE="USA" TVG-LOGO="https://example.com/e.png",ESPN2
            https://example.com/espn2.m3u8
            #EXTINF:-1 group-title="UK",BBC1
            https://example.com/bbc1.m3u8
            #EXTINF:-1 group-title="UK",SkySports
            https://example.com/skysports.m3u8
            #EXTINF:-1 group-title="USA",CartoonNetwork
            https://example.com/cn.m3u8
        """.trimIndent()

        val channels = IptvRepository.parseM3u(m3u)
        assertEquals(4, channels.size)
        assertEquals("USA", channels[0].country)
        assertEquals("https://example.com/e.png", channels[0].logoUrl)
        assertEquals("Sports", channels[0].category)
        assertEquals("News", channels[1].category)
        assertEquals("Sports", channels[2].category)
        assertEquals("Kids", channels[3].category)
    }

    @Test
    fun adaptiveQualityTier_stepsDownStrictlyBelowCurrentHeight() {
        assertEquals(
            AdaptiveQualityTier.CAP_1080P,
            AdaptiveQualityTier.AUTO.nextLowerForHeight(2160)
        )
        assertEquals(
            AdaptiveQualityTier.CAP_720P,
            AdaptiveQualityTier.AUTO.nextLowerForHeight(1080)
        )
        assertEquals("highest", AdaptiveQualityTier.AUTO.vlcAdaptiveLogic)
        assertEquals("highest", AdaptiveQualityTier.CAP_720P.vlcAdaptiveLogic)
        assertEquals("lowest", AdaptiveQualityTier.CAP_360P.vlcAdaptiveLogic)
        assertEquals(
            AdaptiveQualityTier.CAP_480P,
            AdaptiveQualityTier.AUTO.nextLowerForHeight(720)
        )
        assertEquals(
            AdaptiveQualityTier.CAP_360P,
            AdaptiveQualityTier.CAP_480P.nextLowerForHeight(480)
        )
        assertEquals(
            null,
            AdaptiveQualityTier.AUTO.nextLowerForHeight(360)
        )
    }

    @Test
    fun windowboxedFrameProducesUniformAutoZoom() {
        val w = 160
        val h = 90
        val bright = (0xFF shl 24) or (180 shl 16) or (180 shl 8) or 180
        val black = (0xFF shl 24)

        // Windowboxed 16:9 frame: 12.5% black bars on all 4 sides (small rectangle in the center).
        val windowboxed = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 20 until 140 && y in 12 until 78) bright else black
        }
        val wbResult = analyzePixelsBlackBars(windowboxed, w, h)
        assertEquals(BarVerdict.WINDOWBOX_ZOOM, wbResult.verdict)
        assertTrue("Expected zoom ~1.3x, got ${wbResult.zoomFactor}", wbResult.zoomFactor in 1.25f..1.38f)

        // Normal full-frame video: no crop or zoom.
        val full = IntArray(w * h) { bright }
        val fullResult = analyzePixelsBlackBars(full, w, h)
        assertEquals(BarVerdict.FULL_FRAME, fullResult.verdict)
        assertEquals(1f, fullResult.zoomFactor)

        // Letterboxed 4:3 frame (bars top & bottom only): triggers CROP_TO_FIT.
        val letterboxed = IntArray(w * h) { idx ->
            val y = idx / w
            if (y in 12 until 78) bright else black
        }
        val lbResult = analyzePixelsBlackBars(letterboxed, w, h)
        assertEquals(BarVerdict.CROP_TO_FIT, lbResult.verdict)
    }
}
