package com.avp.tv

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.ui.browser.VideoFrames
import com.avp.tv.ui.home.RecentTile
import com.avp.tv.ui.home.featuredEntry
import com.avp.tv.ui.theme.AvpTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HomeTileTest {
    @get:Rule val compose = createComposeRule()

    @Test fun showsProgressOnlyForStartedVideos() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val picture = android.graphics.Bitmap.createBitmap(480, 270, android.graphics.Bitmap.Config.ARGB_8888)
        assertFalse(VideoFrames.isUseful(picture))
        picture.eraseColor(android.graphics.Color.rgb(230, 190, 120))
        assertTrue(VideoFrames.isUseful(picture))
        VideoFrames.save(context, "half", picture)
        assertNotNull(VideoFrames.load(context, "half"))
        val list = listOf(
            WatchHistoryEntity("half", "The Long Film With A Long Title", 1, "/", 1500000, 3000000),
            WatchHistoryEntity("quarter", "Second Video", 1, "/", 700000, 2800000),
            WatchHistoryEntity("done", "Finished Video", 1, "/", 0, 2800000, completed = true),
            WatchHistoryEntity("live", "Live Channel", 1, "/", 0, 0))
        assertEquals("half", featuredEntry(list)?.uri)
        assertNull(featuredEntry(list.drop(2)))
        compose.setContent {
            AvpTheme { Row(Modifier.padding(24.dp), Arrangement.spacedBy(14.dp)) { list.forEach { RecentTile(it) {} } } }
        }
        compose.waitForIdle(); Thread.sleep(600); compose.waitForIdle()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true)
            .assertCountEquals(2)
        compose.onNodeWithText("25:00 / 50:00", substring = true, useUnmergedTree = true).assertIsDisplayed()
        File(context.cacheDir, "tiles.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        VideoFrames.delete(context, "half")
        assertNull(VideoFrames.load(context, "half"))
    }
}
