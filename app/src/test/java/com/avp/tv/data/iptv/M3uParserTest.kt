package com.avp.tv.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Covers [IptvRepository.parseM3u] and [IptvRepository.groupByCountry]. */
class M3uParserTest {

    private fun parse(text: String, defaultCountry: String = "International") =
        IptvRepository.parseM3u(text.trimIndent(), defaultCountry)

    @Test
    fun parsesAllExtinfAttributes() {
        val channels = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="nasa.us" tvg-logo="https://logo/nasa.png" group-title="United States;Science",NASA TV
            https://example.com/nasa.m3u8
            """
        )

        assertEquals(1, channels.size)
        val ch = channels[0]
        assertEquals("NASA TV", ch.name)
        assertEquals("https://example.com/nasa.m3u8", ch.streamUrl)
        assertEquals(ch.streamUrl, ch.id)
        assertEquals("United States", ch.country)
        assertEquals("Science", ch.category)
        assertEquals("https://logo/nasa.png", ch.logoUrl)
        assertEquals("nasa.us", ch.tvgId)
    }

    @Test
    fun countryFallsBackFromGroupToTvgCountryToDefault() {
        val channels = parse(
            """
            #EXTINF:-1 tvg-country="FR",France 24
            https://example.com/f24.m3u8
            #EXTINF:-1,Plain Channel
            https://example.com/plain.m3u8
            """,
            defaultCountry = "Custom Playlist"
        )

        assertEquals("FR", channels[0].country)
        assertEquals("Custom Playlist", channels[1].country)
    }

    @Test
    fun undefinedLikeGroupsNormalizeToInternational() {
        val channels = parse(
            """
            #EXTINF:-1 group-title="Undefined",A
            https://e.com/a
            #EXTINF:-1 group-title="uncategorized",B
            https://e.com/b
            #EXTINF:-1 group-title="Other",C
            https://e.com/c
            """
        )
        assertEquals(listOf("International", "International", "International"), channels.map { it.country })
    }

    @Test
    fun categoryInferredFromNameWhenGroupHasNoSecondaryPart() {
        val channels = parse(
            """
            #EXTINF:-1 group-title="Canada",CBC News Network
            https://e.com/1
            #EXTINF:-1 group-title="Canada",TSN Sports 1
            https://e.com/2
            #EXTINF:-1 group-title="Canada",Cartoon Kids
            https://e.com/3
            #EXTINF:-1 group-title="Canada",Zzz
            https://e.com/4
            """
        )
        assertEquals(listOf("News", "Sports", "Kids", ""), channels.map { it.category })
    }

    @Test
    fun nameUsesTextAfterLastCommaAndFallsBackToUrl() {
        val channels = parse(
            """
            #EXTINF:-1 group-title="A, B",Channel, With Comma
            https://e.com/x
            #EXTINF:-1 group-title="Canada",
            https://e.com/streams/live.m3u8
            """
        )
        assertEquals("With Comma", channels[0].name)
        assertEquals("live.m3u8", channels[1].name)
    }

    @Test
    fun acceptsSupportedSchemesAndSkipsOthers() {
        val channels = parse(
            """
            #EXTINF:-1,Http
            http://e.com/a
            #EXTINF:-1,Rtsp
            rtsp://e.com/b
            #EXTINF:-1,Rtmp
            RTMP://e.com/c
            #EXTINF:-1,File
            file:///sdcard/d.ts
            #EXTINF:-1,Udp
            udp://@239.0.0.1:1234
            """
        )
        assertEquals(listOf("Http", "Rtsp", "Rtmp"), channels.map { it.name })
    }

    @Test
    fun ignoresCommentsBlankLinesAndOrphanUrls() {
        val channels = parse(
            """
            #EXTM3U x-tvg-url="https://epg"
            https://e.com/orphan-before-extinf

            #EXTINF:-1 group-title="Canada",One
            #EXTVLCOPT:http-user-agent=Mozilla
               https://e.com/one   
            https://e.com/orphan-after
            """
        )
        assertEquals(1, channels.size)
        assertEquals("https://e.com/one", channels[0].streamUrl)
    }

    @Test
    fun attributesDoNotLeakIntoNextChannel() {
        val channels = parse(
            """
            #EXTINF:-1 tvg-logo="https://logo/a.png" tvg-id="a" group-title="Canada;News",A
            https://e.com/a
            #EXTINF:-1,B
            https://e.com/b
            """
        )
        val b = channels[1]
        assertEquals("", b.logoUrl)
        assertEquals("", b.tvgId)
        assertEquals("International", b.country)
    }

    @Test
    fun handlesWindowsLineEndingsAndLowercaseExtinf() {
        val text = "#EXTM3U\r\n#extinf:-1 group-title=\"Canada\",CBC\r\nhttps://e.com/cbc\r\n"
        val channels = IptvRepository.parseM3u(text)
        assertEquals(1, channels.size)
        assertEquals("CBC", channels[0].name)
        assertEquals("https://e.com/cbc", channels[0].streamUrl)
    }

    @Test
    fun emptyOrHeaderOnlyPlaylistYieldsNoChannels() {
        assertTrue(IptvRepository.parseM3u("").isEmpty())
        assertTrue(IptvRepository.parseM3u("#EXTM3U\n").isEmpty())
    }

    @Test
    fun groupByCountrySortsCountriesNaturallyWithInternationalLastAndChannelsByName() {
        val channels = parse(
            """
            #EXTINF:-1 group-title="Undefined",World
            https://e.com/w
            #EXTINF:-1 group-title="Canada",Channel 10
            https://e.com/c10
            #EXTINF:-1 group-title="Canada",Channel 2
            https://e.com/c2
            #EXTINF:-1 group-title="Albania",Top
            https://e.com/al
            """
        )

        val groups = IptvRepository.groupByCountry(channels)
        assertEquals(listOf("Albania", "Canada", "International"), groups.map { it.country })
        assertEquals(listOf("Channel 2", "Channel 10"), groups[1].channels.map { it.name })
    }
}
