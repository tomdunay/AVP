package com.avp.tv

import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.network.SmbBrowser
import com.avp.tv.data.sync.MultiTvSyncManager
import com.avp.tv.data.sync.SyncPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun mergePayloads_completedWatchHistoryWinsTieAtSameTimestamp() {
        val ts = System.currentTimeMillis()
        val remoteCompleted = WatchHistoryEntity(
            uri = "smb://nas/Media/movie.mkv",
            title = "Movie",
            serverId = 1L,
            parentPath = "Media",
            positionMs = 0L,
            durationMs = 7_200_000L,
            lastPlayedMs = ts,
            completed = true
        )
        val localUncompleted = remoteCompleted.copy(
            positionMs = 3_000_000L,
            completed = false
        )

        val merged = MultiTvSyncManager.mergePayloads(
            local = SyncPayload(watchHistory = listOf(localUncompleted)),
            remote = SyncPayload(watchHistory = listOf(remoteCompleted))
        )
        assertEquals(1, merged.watchHistory.size)
        assertTrue(merged.watchHistory[0].completed)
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
    fun hasMeaningfulDiff_ignoresMetadataIdsAndDetectsRealChanges() {
        val favA = FavoriteEntity(
            id = 1L,
            alias = "Movies",
            serverId = 2L,
            path = "Media/Movies",
            fullUri = "smb://nas/Media/Movies",
            isDirectory = true,
            protocol = "SMB",
            sortOrder = 0,
            updatedAtMs = 1000L
        )
        val favB = favA.copy(id = 99L, serverId = 5L)
        val p1 = SyncPayload(updatedAtMs = 1000L, favorites = listOf(favA))
        val p2 = SyncPayload(updatedAtMs = 9999L, favorites = listOf(favB))
        assertFalse(MultiTvSyncManager.hasMeaningfulDiff(p1, p2))

        val p3 = p2.copy(favorites = listOf(favB.copy(alias = "Films")))
        assertTrue(MultiTvSyncManager.hasMeaningfulDiff(p1, p3))
    }

    @Test
    fun adaptiveQualityTier_stepsDownStrictlyBelowCurrentHeight() {
        assertEquals(
            com.avp.tv.player.AdaptiveQualityTier.CAP_720P,
            com.avp.tv.player.AdaptiveQualityTier.AUTO.nextLowerForHeight(1080)
        )
        assertEquals(
            com.avp.tv.player.AdaptiveQualityTier.CAP_480P,
            com.avp.tv.player.AdaptiveQualityTier.AUTO.nextLowerForHeight(720)
        )
        assertEquals(
            com.avp.tv.player.AdaptiveQualityTier.CAP_360P,
            com.avp.tv.player.AdaptiveQualityTier.CAP_480P.nextLowerForHeight(480)
        )
        assertEquals(
            null,
            com.avp.tv.player.AdaptiveQualityTier.AUTO.nextLowerForHeight(360)
        )
    }
}
