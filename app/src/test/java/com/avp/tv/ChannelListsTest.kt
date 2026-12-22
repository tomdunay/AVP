package com.avp.tv

import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.player.canSurf
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.channelStep
import com.avp.tv.ui.iptv.ChannelLists
import org.junit.Assert.*
import org.junit.Test

class ChannelListsTest {
    private val channels = (1..4).map {
        NetworkFileItem.video("https://example.invalid/$it", "Channel $it", "Group $it", NetworkProtocol.HTTP)
    }
    private val session = PlaybackSession(channels[0], channels, 0, emptyList(), 0, null, "", isIptv = true)
    private val lists = ChannelLists().create(" Sports ").create("News")
        .add("Sports", channels[2]).add("Sports", channels[1]).add("News", channels[0])

    @Test fun renamePreservesOrderMembershipAndActiveSelection() {
        val active = lists.toggle("Sports")
        val renamed = ChannelLists.decode(active.rename("Sports", " Live ").encode())
        assertEquals(listOf("Live", "News"), renamed.lists.keys.toList())
        assertEquals(active.lists["Sports"], renamed.lists["Live"])
        assertEquals("Live", renamed.active)
        assertEquals("Live", renamed.rename("News", "Daily").active)
        assertEquals("LIVE", renamed.rename("Live", "LIVE").active)
        for (invalid in listOf("  ", " news ", "Live")) assertEquals(renamed, renamed.rename("Live", invalid))
        assertEquals(renamed, renamed.rename("Missing", "New"))
    }

    @Test fun oldListsRemainReadableAndNewLogosSurviveReload() {
        val old = ChannelLists.decode("""{"lists":[{"name":"A","channels":[["https://example.invalid/1","One","US"]]}],"active":"A"}""")
        assertEquals("", old.lists.getValue("A").single().channelLogoUrl)
        val logo = channels[1].copy(channelLogoUrl = "https://example.invalid/logo.png")
        val changed = old.create("B").toggleMembership("A", logo).toggleMembership("B", logo)
        assertEquals(changed, ChannelLists.decode(changed.encode()))
        val removed = changed.toggleMembership("A", logo)
        assertEquals(listOf(logo), removed.lists["B"])
        assertEquals(old.lists["A"], removed.lists["A"])
    }

    @Test fun orderAndSelectionSurviveReload() {
        val edited = lists.toggle("News").toggle("Sports").move("Sports", channels[1].fullUri, -1)
        val loaded = ChannelLists.decode(edited.encode())
        assertEquals(edited, loaded)
        assertEquals(listOf("Sports", "News"), loaded.lists.keys.toList())
        assertEquals("Sports", loaded.active)
        assertEquals(listOf(channels[1], channels[2]), loaded.lists["Sports"])
        assertEquals(lists, loaded.toggle("Sports").move("Sports", channels[1].fullUri, 1))
    }

    @Test fun rejectsDuplicatesAndClearsEmptyOrDeletedSelection() {
        assertEquals(lists, lists.create("SPORTS").create(" ").add("Sports", channels[2].copy(name = "Alias")))
        val active = lists.toggle("News")
        assertNull(active.remove("News", channels[0].fullUri).active)
        assertNull(active.delete("News").active)
        assertEquals("News", active.delete("Sports").active)
        assertNull(lists.create("Empty").toggle("Empty").active)
    }

    @Test fun directSelectionKeepsPlayingAndBothDirectionsEnterTheList() {
        val scoped = lists.toggle("Sports").forPlayback(session.copy(previousChannelItem = channels.last()))
        assertEquals(session.currentItem, scoped.currentItem)
        assertNull(scoped.previousChannelItem)
        assertEquals(-1, scoped.currentIndex)
        assertEquals(0, channelStep(scoped.currentIndex, 1, 2))
        assertEquals(1, channelStep(scoped.currentIndex, -1, 2))
        assertEquals(1, channelStep(0, -1, 2))
        assertEquals(0, channelStep(1, 1, 2))
        assertTrue(canSurf(lists.toggle("News").forPlayback(session.copy(currentItem = channels[3]))))
    }

    @Test fun videosAndInactiveListsRetainOriginalPlayback() {
        val movie = session.copy(isIptv = false)
        assertSame(movie, lists.toggle("Sports").forPlayback(movie))
        assertSame(session, lists.forPlayback(session))
    }
}
