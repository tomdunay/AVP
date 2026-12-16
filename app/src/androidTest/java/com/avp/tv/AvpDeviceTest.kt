package com.avp.tv

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avp.tv.data.db.AvpDatabase
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.ui.components.*
import com.avp.tv.ui.theme.AvpTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AvpDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun channelLabelsAndRecentChecksSurviveReopening() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        org.junit.Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val directory = com.avp.tv.ui.iptv.ChannelDirectory(context)
        val url = "https://example.invalid/channel"
        val label = com.avp.tv.ui.iptv.ChannelLabel("Test", 9876)
        assertTrue(directory.save(url, label))
        for (i in 1L..6L) {
            if (i % 2 == 0L) directory.record(setOf(url), emptySet(), i)
            else directory.record(emptySet(), setOf(url), i)
        }
        val restored = com.avp.tv.ui.iptv.ChannelDirectory(context)
        assertEquals(label, restored.labels.value[url])
        assertEquals(listOf(6L, -5L, 4L, -3L, 2L), restored.checks(url))
        assertTrue(restored.save(url, com.avp.tv.ui.iptv.ChannelLabel("", null)))
    }

    @Test fun browserCanLookPastTheRecentWindow() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AvpDatabase::class.java).build()
        try {
            val history = db.watchHistoryDao()
            db.withTransaction {
                repeat(1250) { i ->
                    history.upsert(WatchHistoryEntity("file$i", "Movie $i", 1, "/", 0, 10000, i.toLong(), true))
                }
            }
            assertEquals(50, history.observeRecent().first().size)
            assertEquals(1250, history.getAll().size)
            assertTrue(history.observeFiles(listOf("file0")).first().single().completed)
        } finally {
            db.close()
        }
    }

    @Test fun resumeLabelShowsBothTimes() {
        val entry = WatchHistoryEntity("sample", "Example", 1, "/", 754000L, 2756000L)
        compose.setContent { AvpTheme { com.avp.tv.ui.home.ResumeCard(entry) {} } }
        compose.onNodeWithText("12:34", substring = true).assertIsDisplayed()
        compose.onNodeWithText("45:56", substring = true).assertIsDisplayed()
    }

    @Test fun narrowToolbarKeepsLastActionReachable() {
        compose.setContent {
            AvpTheme {
                Box(Modifier.width(320.dp)) {
                    AdaptiveHeader(heading = { androidx.tv.material3.Text("Folder") }) {
                        repeat(10) { i -> AvpDialogButton("Action $i") {} }
                    }
                }
            }
        }
        compose.onNodeWithText("Action 9").performScrollTo().assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun remoteCanChooseStartOver() {
        var chosen = ""
        compose.setContent {
            AvpTheme {
                AvpContextDialog("Example", onDismiss = {}) { focus ->
                    AvpDialogActionRow(Icons.Rounded.PlayArrow, "Resume", modifier = Modifier.focusRequester(focus)) { chosen = "resume" }
                    AvpDialogActionRow(Icons.Rounded.PlayArrow, "Start over") { chosen = "start" }
                }
            }
        }
        compose.onNodeWithText("Resume").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Start over").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals("start", chosen) }
    }
}
