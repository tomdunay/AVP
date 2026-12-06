package com.avp.tv

import com.avp.tv.data.cache.DirectoryLruCache
import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.network.SmbBrowser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvpCoreUnitTest {

    @Test
    fun naturalSortOrdersEpisodeNumbersCorrectly() {
        val list = listOf("Episode 10.mkv", "Episode 2.mkv", "Episode 1.mkv", "Episode 20.mkv")
        val sorted = list.sortedWith { a, b -> FileFormatUtils.naturalCompare(a, b) }
        assertEquals(
            listOf("Episode 1.mkv", "Episode 2.mkv", "Episode 10.mkv", "Episode 20.mkv"),
            sorted
        )
    }

    @Test
    fun videoAndSubtitleDetectionWorks() {
        assertTrue(FileFormatUtils.isVideoFile("Interstellar.2014.4K.HDR.mkv"))
        assertTrue(FileFormatUtils.isVideoFile("movie.MP4"))
        assertFalse(FileFormatUtils.isVideoFile("poster.jpg"))
        assertTrue(FileFormatUtils.isSubtitleFile("Interstellar.en.srt"))
        assertTrue(FileFormatUtils.isSubtitleFile("anime.ass"))
        assertTrue(FileFormatUtils.isHiddenFile(".DS_Store"))
        assertFalse(FileFormatUtils.isHiddenFile("Movies"))
    }

    @Test
    fun buildVlcUriEncodesCredentialsAndSpaces() {
        val server = NetworkServer(
            id = 1,
            name = "NAS",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.50",
            port = 445,
            shareName = "Media",
            username = "tom",
            password = "secret",
            domain = "WORKGROUP"
        )
        val uri = FileFormatUtils.buildVlcUri(server, "Sci Fi/Dune Part Two.mkv")
        assertEquals(
            "smb://WORKGROUP;tom:secret@192.168.1.50/Media/Sci%20Fi/Dune%20Part%20Two.mkv",
            uri
        )
    }

    @Test
    fun smbResolveShareAndPathHandlesBothModes() {
        val browser = SmbBrowser()
        val withShare = NetworkServer(name = "NAS", protocol = NetworkProtocol.SMB, host = "10.0.0.2", shareName = "Movies")
        assertEquals("Movies" to "Action/2024", browser.resolveShareAndPath(withShare, "Action/2024"))

        val withoutShare = NetworkServer(name = "NAS", protocol = NetworkProtocol.SMB, host = "10.0.0.2", shareName = "")
        assertEquals("Movies" to "Action/2024", browser.resolveShareAndPath(withoutShare, "Movies/Action/2024"))
    }

    @Test
    fun directoryLruCacheEvictsOldestEntries() {
        val cache = DirectoryLruCache(maxEntries = 2)
        val item = NetworkFileItem("1", "a.mkv", "a.mkv", "smb://h/s/a.mkv", false)
        cache.put("k1", listOf(item))
        cache.put("k2", listOf(item))
        // Access k1 so k2 becomes least-recently used
        cache.get("k1")
        cache.put("k3", listOf(item))

        assertEquals(2, cache.size())
        assertNull(cache.get("k2"))
        assertEquals(1, cache.get("k1")?.items?.size)
        assertEquals(1, cache.get("k3")?.items?.size)
    }

    @Test
    fun formatDurationAndFileSize() {
        assertEquals("1:05:09", FileFormatUtils.formatDuration(3_909_000L))
        assertEquals("4:30", FileFormatUtils.formatDuration(270_000L))
        assertEquals("1.5 GB", FileFormatUtils.formatFileSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun iptvM3uParserGroupsChannelsByCountry() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://a/b.png" group-title="United States;News",NASA TV
            https://example.com/nasa.m3u8
            #EXTINF:-1 group-title="Canada",CBC News
            https://example.com/cbc.m3u8
            #EXTINF:-1 group-title="Undefined",World Stream
            https://example.com/world.m3u8
        """.trimIndent()

        val channels = IptvRepository.parseM3u(sample)
        assertEquals(3, channels.size)
        val groups = IptvRepository.groupByCountry(channels)
        assertEquals(listOf("Canada", "United States", "International"), groups.map { it.country })
        assertEquals("NASA TV", groups[1].channels[0].name)
        assertEquals("News", groups[1].channels[0].category)
    }
}
