package com.avp.tv

import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.ui.browserStack
import org.junit.Assert.*
import org.junit.Test

class BrowserNavigationTest {
    private val server = NetworkServer(name = "NAS", protocol = NetworkProtocol.SMB, host = "nas")
    private val uri = "smb://nas:445/Drive/TV/Series/A%20%2B%20B/Season%201"

    @Test fun backFromOldHistoryRestoresEveryAncestor() {
        val stack = browserStack(server, "A + B/Season 1", uri)
        assertEquals(listOf("NAS", "Drive", "TV", "Series", "A + B", "Season 1"), stack.map { it.label })
        assertEquals("Drive/TV/Series/A + B", stack[4].path)
        assertEquals(uri.substringBeforeLast('/'), stack[4].directUri)
        assertEquals("smb://nas:445/", stack.first().directUri)
    }

    @Test fun favoriteWithNoRelativePathStillHasParents() {
        val stack = browserStack(server, "", uri)
        assertEquals("Drive/TV/Series/A + B/Season 1", stack.last().path)
        assertEquals("smb://nas:445/Drive", stack[1].directUri)
    }

    @Test fun savedShareStaysAtItsOwnRoot() {
        val stack = browserStack(server.copy(shareName = "Drive/TV"), "Season 1", uri)
        assertEquals("smb://nas:445/Drive/TV", stack.first().directUri)
        assertEquals("Series/A + B/Season 1", stack.last().path)
        assertEquals("NAS", stack.first().label)
    }

    @Test fun opaqueNonSmbEndpointKeepsOriginalPath() {
        val stack = browserStack(server.copy(protocol = NetworkProtocol.UPNP), "TV/Show", "upnp://device/id")
        assertEquals(listOf("", "TV", "TV/Show"), stack.map { it.path })
        assertNull(stack[1].directUri)
    }
}
