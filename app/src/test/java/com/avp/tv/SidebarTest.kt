package com.avp.tv

import com.avp.tv.ui.NavSection
import org.junit.Assert.*
import org.junit.Test

class SidebarTest {
    @Test fun defaultsAndHiddenStartup() {
        assertTrue(NavSection.entries.all { it.visibleInRail(emptySet()) })
        val hidden = setOf("NETWORK", "IPTV")
        assertFalse(NavSection.IPTV.visibleInRail(hidden))
        assertEquals(NavSection.HOME, NavSection.NETWORK.visibleOrFallback(hidden))
        assertEquals(NavSection.RECENT, NavSection.RECENT.visibleOrFallback(hidden))
    }

    @Test fun settingsAlwaysRemainsReachable() {
        val hidden = NavSection.entries.map { it.name }.toSet()
        assertEquals(listOf(NavSection.SETTINGS), NavSection.entries.filter { it.visibleInRail(hidden) })
        assertEquals(NavSection.SETTINGS, NavSection.IPTV.visibleOrFallback(hidden))
    }
}
