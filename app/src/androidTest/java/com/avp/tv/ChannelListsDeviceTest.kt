package com.avp.tv

import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.player.PlayerScreen
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.iptv.ChannelListDialog
import com.avp.tv.ui.iptv.ChannelListStore
import com.avp.tv.ui.iptv.ChannelLists
import com.avp.tv.ui.theme.AvpTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import java.util.UUID

@OptIn(ExperimentalTestApi::class)
class ChannelListsDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AvpApplication
    @Before fun isolatedApp() = Assume.assumeTrue(app.packageName.endsWith(".lab"))

    @Test fun editorCreatesActivatesReordersAndRemoves() {
        val one = NetworkFileItem.video("https://example.invalid/a", "One", "US", NetworkProtocol.HTTP)
        val two = NetworkFileItem.video("https://example.invalid/b", "Two", "CA", NetworkProtocol.HTTP)
        val state = mutableStateOf(ChannelLists().create("News").add("News", one).add("News", two))
        compose.setContent {
            AvpTheme {
                ChannelListDialog(state.value, null, { state.value = it(state.value) }) {}
            }
        }
        compose.onNodeWithText("New channel list").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Sports")
        compose.onNodeWithText("Create list").performClick()
        compose.onNodeWithText("Sports", substring = true).assertExists()
        compose.onNodeWithText("News", substring = true).performClick()
        compose.onNodeWithText("Activate").performClick()
        compose.onNodeWithText("Deactivate").assertExists()
        Assert.assertEquals("News", state.value.active)
        compose.onAllNodesWithContentDescription("Move right")[0].performClick()
        compose.waitForIdle()
        Assert.assertEquals(listOf(two, one), state.value.lists["News"])
        compose.onAllNodesWithContentDescription("Move left")[1].performClick()
        compose.waitForIdle()
        Assert.assertEquals(listOf(one, two), state.value.lists["News"])
        compose.onAllNodesWithContentDescription("Remove")[1].performClick()
        compose.waitForIdle()
        Assert.assertEquals(listOf(one), state.value.lists["News"])
        compose.onNodeWithText("Delete list").performClick()
        compose.onNodeWithText(app.getString(R.string.yes_delete)).performClick()
        compose.waitForIdle()
        Assert.assertNull(state.value.active)
        Assert.assertEquals(setOf("Sports"), state.value.lists.keys)
    }

    @Test fun hudAddsToChosenList() {
        val file = silentClip(app.cacheDir, "channel-list.wav", 60)
        val item = NetworkFileItem.video(Uri.fromFile(file).toString(), "Live test", "US", NetworkProtocol.HTTP)
        val lists = mutableStateOf(ChannelLists().create("News").create("Sports"))
        compose.setContent {
            var picking by remember { mutableStateOf(false) }
            AvpTheme {
                PlayerScreen(PlaybackSession(item, listOf(item), 0, emptyList(), 0, null, "US", isIptv = true),
                    AppSettings(), onSaveProgress = { _, _ -> }, onPlayNext = { false }, onPlayPrevious = { false },
                    onExit = {}, onAddChannelToList = { picking = true })
                if (picking) ChannelListDialog(lists.value, item, { lists.value = it(lists.value) }) { picking = false }
            }
        }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Add to list").performClick()
        compose.onNodeWithText("Sports", substring = true).performClick()
        Assert.assertEquals(listOf(item), lists.value.lists["Sports"])
        Assert.assertTrue(lists.value.lists.getValue("News").isEmpty())
    }

    @Test fun switchingUsesOnlyActiveListAndRestoresSource() = runBlocking {
        val store = ChannelListStore(app)
        val initial = store.data.first()
        val name = UUID.randomUUID().toString()
        val source = (1..3).map { IptvChannel("$it", "Channel $it", "https://example.invalid/$it", "US") }
        val other = NetworkFileItem.video("https://example.invalid/4", "Four", "CA", NetworkProtocol.HTTP)
        val first = NetworkFileItem.video(source[0].streamUrl, source[0].name, "US", NetworkProtocol.HTTP)
        val vm = withContext(Dispatchers.Main) { MainViewModel(app) }
        try {
            store.update { it.create(name).add(name, first).add(name, other).toggle(name) }
            withTimeout(5000) { vm.channelLists.first { it.active == name } }
            withContext(Dispatchers.Main) {
                vm.playIptvChannel(source[1], source, 1)
                Assert.assertTrue(vm.playPreviousInPlaylist())
                Assert.assertFalse(vm.jumpToLastChannel())
                Assert.assertFalse(vm.playInPlaylist(2))
            }
            withTimeout(5000) { vm.playbackSession.first { it?.currentItem == other } }
            withContext(Dispatchers.Main) { Assert.assertTrue(vm.playNextInPlaylist()) }
            withTimeout(5000) { vm.playbackSession.first { it?.currentItem == first } }
            store.update { it.toggle(name) }
            withTimeout(5000) { vm.playbackSession.first { it?.playlist?.size == 3 } }
            withContext(Dispatchers.Main) { Assert.assertTrue(vm.playNextInPlaylist()) }
            withTimeout(5000) { vm.playbackSession.first { it?.currentItem?.fullUri == source[1].streamUrl } }
        } finally {
            store.update { initial }
            withContext(Dispatchers.Main) { vm.closePlayer() }
        }
        Unit
    }
}
