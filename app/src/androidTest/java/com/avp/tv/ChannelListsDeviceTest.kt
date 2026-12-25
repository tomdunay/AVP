package com.avp.tv

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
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

    @Test fun renameSelectedList() {
        val item = NetworkFileItem.video("https://example.invalid/a", "One", "US", NetworkProtocol.HTTP)
        val state = mutableStateOf(ChannelLists().create("Sports").create("News").add("News", item).toggle("News"))
        compose.setContent {
            AvpTheme { ChannelListDialog(state.value, null, { state.value = it(state.value) }) {} }
        }
        compose.onNodeWithContentDescription("Rename channel list").performClick()
        val field = compose.onNode(hasSetTextAction())
        field.assertTextContains("News").performTextReplacement("sports")
        compose.onNodeWithText("That name is already in use.").assertExists()
        compose.onNodeWithText("Rename").assertDoesNotExist()
        field.performTextReplacement("World")
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        Assert.assertEquals("World", state.value.active)
        compose.onNodeWithText("One").assertIsDisplayed()
        compose.onNodeWithText("News").assertDoesNotExist()
    }

    @Test fun editorCreatesActivatesReordersAndRemoves() {
        val one = NetworkFileItem.video("https://example.invalid/a", "One", "US", NetworkProtocol.HTTP)
        val two = NetworkFileItem.video("https://example.invalid/b", "Two", "CA", NetworkProtocol.HTTP)
        val state = mutableStateOf(ChannelLists().create("News").add("News", one).add("News", two))
        compose.setContent {
            AvpTheme {
                ChannelListDialog(state.value, null, { state.value = it(state.value) }) {}
            }
        }
        compose.onNode(hasText("New channel list") or hasContentDescription("New channel list")).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Sports")
        compose.onNodeWithText("Create list").performClick()
        compose.onNode(hasText("Sports") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("News", substring = true).performClick()
        compose.onNode(hasText("Activate") or hasContentDescription("Activate")).performClick()
        compose.onNode(hasText("Deactivate") or hasContentDescription("Deactivate")).assertExists()
        Assert.assertEquals("News", state.value.active)
        val moveOne = compose.onNodeWithContentDescription("Move One")
        moveOne.performSemanticsAction(SemanticsActions.RequestFocus)
        moveOne.performKeyInput { keyDown(Key.DirectionCenter) }
        compose.mainClock.advanceTimeBy(550)
        moveOne.performKeyInput { keyUp(Key.DirectionCenter); pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        moveOne.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        Assert.assertEquals(listOf(two, one), state.value.lists["News"])
        moveOne.performTouchInput {
            val grip = Offset(20f, centerY)
            swipe(grip, grip - Offset(0f, height.toFloat()), 350)
        }
        compose.waitForIdle()
        Assert.assertEquals(listOf(one, two), state.value.lists["News"])
        compose.onAllNodesWithContentDescription("Remove")[1].performClick()
        compose.waitForIdle()
        Assert.assertEquals(listOf(one), state.value.lists["News"])
        compose.onNodeWithContentDescription("Delete list").performClick()
        compose.onNodeWithText(app.getString(R.string.yes_delete)).performClick()
        compose.waitForIdle()
        Assert.assertNull(state.value.active)
        Assert.assertEquals(setOf("Sports"), state.value.lists.keys)
    }

    @Test fun longListKeepsTheSelectedChannelInView() {
        val entries = listOf("Arena Sports", "Field & Track", "Racing Live", "Court Central", "Summit", "Game Night",
            "Football HD", "Paddock", "Sport Extra", "Arena Two", "Tennis", "World Sports").mapIndexed { i, title ->
            NetworkFileItem.video("https://example.invalid/$i", title, "United Kingdom", NetworkProtocol.HTTP)
        }
        val lists = mutableStateOf(ChannelLists(mapOf("Sports" to entries, "News" to entries.take(6),
            "Movies" to entries.take(8), "Music" to entries.take(3)), "Sports"))
        compose.setContent {
            AvpTheme { ChannelListDialog(lists.value, null, { lists.value = it(lists.value) }) {} }
        }
        val grip = compose.onNodeWithContentDescription("Move Arena Sports")
        grip.performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("preview") == "true") {
            Thread.sleep(600)
            val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            java.io.File(app.cacheDir, "channel-manager.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            image.recycle()
        }
        grip.performKeyInput { keyDown(Key.DirectionCenter) }
        compose.mainClock.advanceTimeBy(550)
        grip.performKeyInput { keyUp(Key.DirectionCenter) }
        repeat(8) {
            grip.performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
        }
        grip.assertIsDisplayed().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        Assert.assertEquals(entries.first(), lists.value.lists.getValue("Sports")[8])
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
        compose.onNodeWithText(app.getString(R.string.more)).performClick()
        compose.onNodeWithText("Add to list").performScrollTo().performClick()
        compose.onNodeWithText("Sports", substring = true).performClick()
        compose.onNodeWithText("News").performClick()
        Assert.assertEquals(listOf(item), lists.value.lists["News"])
        compose.onNodeWithText("News").performClick()
        compose.onNodeWithText("Done").performClick()
        Assert.assertEquals(listOf(item), lists.value.lists["Sports"])
        Assert.assertTrue(lists.value.lists.getValue("News").isEmpty())
    }

    @Test fun switcherKeepsTheCurrentChannelAndChangesTheLineup() {
        val one = NetworkFileItem.video("https://example.invalid/a", "One", "US", NetworkProtocol.HTTP)
        val two = NetworkFileItem.video("https://example.invalid/b", "Two", "CA", NetworkProtocol.HTTP)
        val state = mutableStateOf(ChannelLists().create("News").add("News", one)
            .create("Sports").add("Sports", two).toggle("News"))
        val session = PlaybackSession(one, listOf(one, two), 0, emptyList(), 0, null, "US", isIptv = true)
        var closed = false
        compose.setContent {
            AvpTheme {
                ChannelListDialog(state.value, null, { state.value = it(state.value) }, switching = true) { closed = true }
            }
        }
        compose.onNodeWithText("Sports").performClick()
        Assert.assertTrue(closed)
        Assert.assertEquals(one, state.value.forPlayback(session).currentItem)
        Assert.assertEquals(listOf(two), state.value.forPlayback(session).playlist)
        compose.onNodeWithText("Original lineup").performClick()
        Assert.assertNull(state.value.active)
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
