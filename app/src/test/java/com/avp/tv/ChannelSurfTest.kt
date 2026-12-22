package com.avp.tv

import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.player.ChannelSurf
import com.avp.tv.player.ChannelSurf.Banner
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
}
