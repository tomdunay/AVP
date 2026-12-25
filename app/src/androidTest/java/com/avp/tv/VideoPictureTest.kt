package com.avp.tv

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.ui.browser.VideoFrames
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test

class VideoPictureTest {
    @Test fun usefulPicturesAreKeptUntilDeleted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val picture = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        assertFalse(VideoFrames.isUseful(picture))
        picture.eraseColor(android.graphics.Color.rgb(230, 190, 120))
        assertTrue(VideoFrames.isUseful(picture))
        VideoFrames.save(context, "half", picture)
        assertNotNull(VideoFrames.load(context, "half"))
        VideoFrames.delete(context, "half")
        assertNull(VideoFrames.load(context, "half"))
    }
}
