package com.avp.tv

import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.ui.modern.SourceColors
import com.avp.tv.ui.iptv.slowChannels
import com.avp.tv.player.qualityChoices
import com.avp.tv.player.parseHlsVariants
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.ui.HomeData
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.cleanTitle
import com.avp.tv.data.network.IndexedFile
import com.avp.tv.data.network.LibraryIndex
import com.avp.tv.data.network.findFiles
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.iptv.foldText
import com.avp.tv.ui.modern.HelpTopic
import com.avp.tv.ui.modern.TopTab
import com.avp.tv.ui.modern.helpLines
import com.avp.tv.ui.modern.searchName
import com.avp.tv.ui.modern.startTab
import com.avp.tv.ui.modern.topTab
import com.avp.tv.data.iptv.ChannelWatch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ModernUiTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun titlesLoseReleaseTags() {
        assertEquals("The Matrix 1999", cleanTitle("The.Matrix.1999.1080p.BluRay.x264-GRP.mkv"))
        assertEquals("Holiday 2019", cleanTitle("Holiday 2019.mp4"))
        assertEquals("Up", cleanTitle("Up [1080p].mkv"))
        assertEquals("1080p", cleanTitle("1080p.mkv"))
        assertEquals("Some.Folder.1080p", cleanTitle("Some.Folder.1080p"))
        assertEquals("BBC One HD", cleanTitle("BBC One HD"))
    }

    @Test fun episodesReadAsSeriesAndNumber() {
        assertEquals("Slow Horses · S1 E4", cleanTitle("Slow.Horses.S01E04.1080p.WEB-DL.mkv"))
        assertEquals("Slow Horses · S1 E4 · Visiting Hours", cleanTitle("Slow.Horses.S01E04.Visiting.Hours.720p.mkv"))
    }

    @Test fun everyTabButSettingsCanBeHidden() {
        val all = TopTab.entries.map { it.hiddenKey }.toSet()
        assertEquals(listOf(TopTab.SETTINGS, TopTab.HELP), TopTab.entries.filter { it.isShown(all) })
        assertEquals(TopTab.SETTINGS, startTab(all))
        assertEquals(TopTab.LIVE, startTab(setOf(TopTab.HOME.hiddenKey)))
        assertEquals(TopTab.HOME, startTab(emptySet()))
        // Left over from the menu older versions had.
        assertTrue(TopTab.LIBRARY.isShown(setOf("NETWORK")))
        assertTrue(TopTab.entries.all { it.isShown(emptySet()) })
    }

    @Test fun helpLeavesOutPagesThatAreHidden() {
        val noLibrary = setOf(TopTab.LIBRARY.hiddenKey)
        assertTrue(HelpTopic.VIDEOS.isShown(emptySet()))
        assertTrue(!HelpTopic.VIDEOS.isShown(noLibrary))
        fun titles(hidden: Set<String>, tv: Boolean = true) = HelpTopic.entries.filter { it.isShown(hidden) }
            .flatMap { helpLines(it, tv, hidden) }.map { it.title }
        assertTrue(R.string.help_no_videos_t !in titles(noLibrary))
        assertTrue(R.string.help_dead_t !in titles(setOf(TopTab.LIVE.hiddenKey)))
        for (tv in listOf(true, false)) for (topic in HelpTopic.entries) {
            val lines = helpLines(topic, tv, emptySet())
            assertTrue(lines.isNotEmpty())
            assertEquals(lines.size, lines.map { it.title }.distinct().size)
        }
        assertEquals(TopTab.HELP, topTab(NavSection.HOME, browsing = true, searching = true, helping = true))
    }

    @Test fun openPageDecidesTheHighlightedTab() {
        assertEquals(TopTab.LIBRARY, topTab(NavSection.HOME, browsing = true, searching = false))
        assertEquals(TopTab.SEARCH, topTab(NavSection.HOME, browsing = false, searching = true))
        assertEquals(TopTab.LIBRARY, topTab(NavSection.NETWORK, browsing = false, searching = false))
        assertEquals(TopTab.LIVE, topTab(NavSection.IPTV, browsing = false, searching = false))
    }

    @Test fun hidingLibraryClosesEveryWayToTheServers() {
        fun video(uri: String, serverId: Long) = WatchHistoryEntity(uri, uri, serverId, "", positionMs = 9_000, durationMs = 90_000)
        fun saved(uri: String, serverId: Long, protocol: String = "SMB", dir: Boolean = false) = FavoriteEntity(
            serverId = serverId, alias = uri, path = "", fullUri = uri, isDirectory = dir, protocol = protocol)
        val channel = saved("http://tv/one.m3u8", 0, "HTTP")
        val country = saved("iptv-country://France", 0, "IPTV_COUNTRY", dir = true)
        val data = HomeData(
            unfinished = listOf(video("smb://nas/a.mkv", 1), video("http://dav/b.mkv", 2), video("http://tv/film.m3u8", 0)),
            watched = emptyList(), channels = listOf(channel), recentChannels = emptyList(),
            places = listOf(saved("smb://nas/Movies", 1, dir = true), saved("smb://found/Movies", 0, dir = true), country),
            servers = listOf(server))
        val closed = data.without(hideLibrary = true, hideLive = false)
        assertEquals(listOf("http://tv/film.m3u8"), closed.unfinished.map { it.uri })
        assertEquals(listOf(country), closed.places)
        assertEquals(listOf(channel), closed.channels)
        assertTrue(closed.servers.isEmpty())
        val noLive = data.without(hideLibrary = false, hideLive = true)
        assertTrue(noLive.channels.isEmpty() && country !in noLive.places)
        assertEquals(listOf(server), noLive.servers)
    }

    private val server = NetworkServer(id = 7, name = "NAS", protocol = NetworkProtocol.FTP, host = "nas", port = 21)
    private fun item(path: String, dir: Boolean) = NetworkFileItem(id = path,
        name = path.substringAfterLast('/'), path = path, fullUri = "ftp://nas/$path", isDirectory = dir, protocol = NetworkProtocol.FTP)

    @Test fun indexWalksFoldersAndIsStored() = runBlocking {
        val tree = mapOf(
            "" to listOf(item("Movies", true), item("Broken", true), item("@eaDir", true), item("notes.txt", false)),
            "Movies" to listOf(item("Movies/Amélie.2001.mkv", false), item("Movies", true)))
        val index = LibraryIndex(temp.root) { _, path, _ -> tree[path] ?: throw IOException("unreadable") }
        assertTrue(index.isStale(7))
        val found = index.scan(server)
        assertEquals(listOf("Movies", "Broken", "Amélie.2001.mkv"), found.map { it.name })
        assertEquals("Movies", found.last().parentPath)
        assertEquals(found, index.load(server))
        assertFalse(index.isStale(7))
        index.forget(7)
        assertTrue(index.load(server).isEmpty())
    }

    @Test(expected = IOException::class) fun unreachableServerIsReported(): Unit = runBlocking {
        LibraryIndex(temp.root) { _, _, _ -> throw IOException("off") }.scan(server)
    }

    @Test fun searchIgnoresAccentsAndNeedsEveryWord() {
        val files = listOf("Amélie 2001", "The Matrix", "Matrix Reloaded").map {
            foldText(it) to IndexedFile(it, it, it, false, 1, "")
        }
        val episode = IndexedFile("Slow.Horses.S01E04.mkv", "", "", false, 1, "").let { searchName(it) to it }
        assertEquals(1, findFiles(listOf(episode), "slow s01").size)
        assertEquals(1, findFiles(listOf(episode), "slow s1 e4").size)
        assertEquals(listOf("Amélie 2001"), findFiles(files, foldText("amelie")).map { it.name })
        assertEquals(listOf("Matrix Reloaded", "The Matrix"), findFiles(files, "matrix").map { it.name })
        assertEquals(listOf("Matrix Reloaded"), findFiles(files, "matrix rel").map { it.name })
    }

    private val day = 86_400_000L
    private val minute = 60_000L

    @Test fun mostWatchedChannelsComeFirst() {
        var watched = emptyMap<String, ChannelWatch>()
        watched = ChannelWatch.record(watched, "news", 60 * minute, 0)
        watched = ChannelWatch.record(watched, "sport", 90 * minute, 0)
        assertEquals(watched, ChannelWatch.record(watched, "flicked", 20_000, 0))
        assertEquals(mapOf("sport" to 0, "news" to 1), ChannelWatch.ranks(watched, day))
        // A favorite of two months ago sinks below what is watched now.
        val later = 60 * day
        watched = ChannelWatch.record(watched, "news", 10 * minute, later)
        assertEquals(mapOf("news" to 0, "sport" to 1), ChannelWatch.ranks(watched, later))
    }

    @Test fun oneLongNightDoesNotOutweighRegularUse() {
        var watched = ChannelWatch.record(emptyMap(), "left on", 12 * 60 * minute, 0)
        repeat(7) { watched = ChannelWatch.record(watched, "daily", 45 * minute, it * day) }
        assertEquals(0, ChannelWatch.ranks(watched, 7 * day)["daily"])
    }

    @Test fun qualityChoicesKeepTheSoundAndListEachQualityOnce() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a1",NAME="English",URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=1920x1080,AUDIO="a1"
            v9.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080,AUDIO="a1"
            v8.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720,AUDIO="a1"
            v6.m3u8
        """.trimIndent()
        val choices = qualityChoices("https://tv/ch", parseHlsVariants("https://tv/ch", master))
        assertEquals(listOf(1080, 720), choices.map { it.maxHeight })
        assertTrue(choices.all { it.url == "https://tv/ch" })
        // Without separate sound the second 1080p bitrate can be played by its own address.
        val joined = qualityChoices("https://tv/ch", parseHlsVariants("https://tv/ch", master.replace(",AUDIO=\"a1\"", "")))
        assertEquals(listOf("https://tv/ch", "https://tv/v8.m3u8", "https://tv/ch"), joined.map { it.url })
    }

    @Test fun slowChannelsStandOutFromTheRest() {
        assertEquals(setOf("c"), slowChannels(mapOf("a" to 300L, "b" to 400L, "c" to 2_000L)))
        // On a slow network everything takes long; that is not the channel's fault.
        assertEquals(emptySet<String>(), slowChannels(mapOf("a" to 1_600L, "b" to 1_700L, "c" to 1_900L)))
        assertEquals(emptySet<String>(), slowChannels(emptyMap()))
    }

    @Test fun everySourceHasItsOwnColor() {
        val colors = IptvSource.entries.map(SourceColors::of)
        assertEquals(colors.size, colors.toSet().size)
        assertEquals(SourceColors.of(IptvSource.ROKU), SourceColors.of(IptvSource.ROKU.groupKey("Animals")))
    }

    @Test fun searchShowsOnlyWorkingChannelsInOrder() = kotlinx.coroutines.runBlocking {
        var time = 0L
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val check = com.avp.tv.ui.iptv.SearchCheck({ time }) { url ->
            asked += url
            if (url == "a") kotlinx.coroutines.delay(60)
            url != "b"
        }
        val found = listOf("a", "b", "c").map(::searchChannel)
        val states = ArrayList<com.avp.tv.ui.iptv.SearchCheckState>()
        check.run(found) { states += it }
        assertEquals(listOf("a", "c"), states.last().working.map { it.streamUrl })
        assertEquals(1, states.last().offline)
        assertTrue(states.last().done)
        // Answers are remembered, but an offline channel gets another chance soon.
        check.run(found) { states += it }
        assertEquals(3, asked.size)
        time = 5 * 60_000L
        check.run(found) { states += it }
        assertEquals(listOf("b"), asked.drop(3))
        assertEquals(2, states.last().working.size)
    }

    @Test fun searchStopsCheckingOnceThereAreEnoughChannels() = kotlinx.coroutines.runBlocking {
        val asked = java.util.concurrent.atomic.AtomicInteger()
        val check = com.avp.tv.ui.iptv.SearchCheck({ 0L }) { asked.incrementAndGet(); true }
        var last = com.avp.tv.ui.iptv.SearchCheckState()
        check.run(List(400) { searchChannel("u$it") }) { last = it }
        assertTrue(last.done && last.working.size >= com.avp.tv.ui.iptv.SearchCheck.ENOUGH)
        assertTrue(asked.get() < 200)
    }

    @Test fun searchListStaysAfterWatchingAChannel() {
        fun state(vararg urls: String, done: Boolean) =
            com.avp.tv.ui.iptv.SearchCheckState(urls.map(::searchChannel), checked = urls.size, total = 5, done = done)
        val results = com.avp.tv.ui.modern.SearchResults()
        fun shown() = results.check.working.map { it.streamUrl }
        results.show("news", state("a", "b", "c", done = false), last = true)
        assertEquals(null, results.settled)
        // Back before the check was over: it goes on without taking anything away.
        results.checking("news")
        results.show("news", state("a", done = false), last = false)
        results.show("news", state("a", done = true), last = false)
        assertEquals(listOf("a", "b", "c"), shown())
        results.show("news", state("a", "c", "d", "e", done = true), last = true)
        assertEquals(listOf("a", "c", "d", "e"), shown())
        assertEquals("news", results.settled)
        // Another search starts over.
        results.show("sport", state("x", done = false), last = true)
        assertEquals(listOf("x"), shown())
        results.clear()
        assertTrue(shown().isEmpty() && results.settled == null)
    }

    @Test fun searchSuggestsHowNamesGoOn() = kotlinx.coroutines.runBlocking {
        fun channel(name: String, country: String = "US", category: String = "") =
            com.avp.tv.data.iptv.IptvChannel(name, name, "https://tv.example/$name", country, category = category)
        val catalog = com.avp.tv.ui.iptv.ChannelSearch(listOf(
            com.avp.tv.data.iptv.IptvCountryGroup("US", listOf(channel("BBC News (720p)"), channel("CNN News HD"), channel("News Nation"),
                channel("Newsmax", category = "News"), channel("Old news Nation"), channel("Knews"))),
            com.avp.tv.data.iptv.IptvCountryGroup("Netherlands", listOf(channel("NPO 1", "Netherlands")))))
        val (groups, names) = catalog.complete("ne", emptySet())
        assertEquals(setOf("News", "Netherlands"), groups.toSet())
        assertEquals(listOf("News", "Newsmax"), names)
        // A finished word goes on to the next one, but not to the picture quality.
        assertEquals(listOf("Newsmax", "News Nation").sorted(), catalog.complete("news", emptySet()).second.sorted())
        assertTrue(catalog.complete("nation", emptySet()).second.isEmpty())
        val shown = com.avp.tv.ui.iptv.suggestions("ne", listOf("Netflix", "cnn"), groups, listOf("New Girl"), names)
        assertEquals("Netflix", shown.first().text)
        assertTrue(shown.first().recent)
        assertEquals(1, shown.count { it.text == "News" })
        assertEquals(listOf("Netflix", "cnn"), com.avp.tv.ui.iptv.suggestions("", listOf("Netflix", "cnn"), groups, emptyList(), names).map { it.text })
    }

    @Test fun recentSearchesKeepTheWholeWord() {
        var recent = listOf("sport", "ne")
        recent = com.avp.tv.ui.iptv.addRecentSearch(recent, " news ")
        assertEquals(listOf("news", "sport"), recent)
        recent = com.avp.tv.ui.iptv.addRecentSearch(recent, "Sport")
        assertEquals(listOf("Sport", "news"), recent)
        assertEquals(recent, com.avp.tv.ui.iptv.addRecentSearch(recent, "x"))
        val many = (1000..1120).fold(emptyList<String>()) { list, i -> com.avp.tv.ui.iptv.addRecentSearch(list, "s$i") }
        assertEquals(100, many.size)
        assertEquals("s1120", many.first())
    }

    private fun searchChannel(url: String) = com.avp.tv.data.iptv.IptvChannel(url, url, url, "US")

    @Test fun onlyLiveChannelsLoseTheirRunningTime() {
        fun entry(uri: String, server: Long = 0, duration: Long = 60_000) =
            com.avp.tv.data.db.WatchHistoryEntity(uri, "x", server, "", 30_000, duration, 1)
        val mistimed = { it: com.avp.tv.data.db.WatchHistoryEntity -> com.avp.tv.player.isMistimedChannel(it) }
        assertTrue(mistimed(entry("https://tv.example/live/index.m3u8?a=b.mp4")))
        assertTrue(!mistimed(entry("https://tv.example/live/index.m3u8", duration = 0)))
        assertTrue(!mistimed(entry("https://films.example/film.mp4?token=1")))
        assertTrue(!mistimed(entry("https://nas.example/show/stream", server = 3)))
        assertTrue(!mistimed(entry("smb://nas/films/film.mkv")))
    }

    @Test fun onlyLiveTvLosesTheProgressBar() {
        fun live(uri: String, iptv: Boolean): Boolean {
            val item = com.avp.tv.data.model.NetworkFileItem.video(uri, "x", "", com.avp.tv.data.model.NetworkProtocol.HTTP, 0)
            return com.avp.tv.player.isLiveChannel(com.avp.tv.ui.PlaybackSession(item, listOf(item), 0, emptyList(), 0, null, "", isIptv = iptv))
        }
        assertTrue(live("https://tv.example/live/index.m3u8", true))
        assertTrue(live("https://tv.example/live/index.m3u8", false))
        assertTrue(!live("https://tv.example/movies/film.mkv", true))
        assertTrue(!live("smb://nas/films/film.mkv", false))
    }

    @Test fun findsLogosOnlyForTheChannelsAskedFor() {
        val group = com.avp.tv.data.iptv.IptvCountryGroup("US", listOf(
            searchChannel("a").copy(logoUrl = "a.png"), searchChannel("b").copy(logoUrl = "b.png"), searchChannel("c")))
        assertEquals(mapOf("a" to "a.png"), com.avp.tv.data.iptv.findLogos(listOf(group), setOf("a", "c")))
    }

    @Test fun onlyDarkLetteringGetsALightPlate() {
        val black = 0xFF101010.toInt(); val white = -1; val clear = 0
        assertTrue(com.avp.tv.ui.modern.isDarkArtwork(List(100) { if (it < 40) black else clear }))
        assertTrue(!com.avp.tv.ui.modern.isDarkArtwork(List(100) { if (it < 40) white else clear }))
        // A logo with its own dark background is readable as it is.
        assertTrue(!com.avp.tv.ui.modern.isDarkArtwork(List(100) { black }))
    }
}
