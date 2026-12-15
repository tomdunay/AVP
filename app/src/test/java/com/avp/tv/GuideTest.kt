package com.avp.tv

import com.avp.tv.data.iptv.*
import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    @Test fun xmlTvTimeZonesAndExpiry() {
        val input = """
            <tv>
              <programme channel="abc" start="20260101133000 +0100" stop="20260101143000 +0100">
                <title>After</title><desc>Live &amp; local</desc>
              </programme>
              <programme channel="abc" start="20260101110000 +0000" stop="20260101123000 +0000"><title>Now</title></programme>
              <programme channel="abc" start="20260101090000 +0000" stop="20260101110000 +0000"><title>Before</title></programme>
            </tv>
        """.trimIndent()
        val now = java.time.Instant.parse("2026-01-01T12:00:00Z").toEpochMilli()
        val shows = XmlTv.parse(input.byteInputStream(), now).getValue("abc")
        assertEquals(listOf("Now", "After"), shows.map { it.title })
        assertEquals("Live & local", shows.last().description)
        assertEquals(shows.first().end, shows.last().start)
    }

    @Test fun channelIdsDoNotCarryOver() {
        val playlist = """
            #EXTM3U
            #EXTINF:-1 tvg-id="abc",One
            https://example.org/a
            #EXTINF:-1,Two
            https://example.org/b
        """.trimIndent()
        assertEquals(listOf("abc", ""), IptvRepository.parseM3u(playlist).map { it.guideId })
    }
}
