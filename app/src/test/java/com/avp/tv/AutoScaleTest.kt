package com.avp.tv

import com.avp.tv.player.BarVerdict
import com.avp.tv.player.analyzePixelsBlackBars
import com.avp.tv.player.matchingZoom
import org.junit.Assert.*
import org.junit.Test

class AutoScaleTest {
    private fun frame(x: IntRange, y: IntRange, logo: Boolean = false) =
        analyzePixelsBlackBars(IntArray(160 * 90) { i ->
            val col = i % 160
            val row = i / 160
            when {
                col in x && row in y -> 0xffa0c8dd.toInt()
                logo && col in 134..157 && row in 3..14 -> -1
                else -> 0xff101010.toInt()
            }
        }, 160, 90)

    @Test fun cornerLogoAndNoisyBlackDoNotHideFourBorders() {
        val result = frame(20..139, 11..78, logo = true)
        assertEquals(BarVerdict.WINDOWBOX_ZOOM, result.verdict)
        assertEquals(1.324f, result.zoomFactor, .002f)
    }

    @Test fun pillarboxedPlutoOnTabletUsesHeightWithoutCroppingOnTv() {
        val result = frame(20..139, 0..89)
        assertEquals(1f, result.zoomFor(1f, 1f), .001f)
        assertEquals(10f / 9f, result.zoomFor(1f, .9f), .001f)
    }

    @Test fun widescreenInsideNarrowBroadcastUsesBothKindsOfBars() {
        val result = frame(0..159, 11..78)
        assertEquals(1.324f, result.zoomFor(.75f, 1f), .002f)
        assertEquals(1f, result.zoomFor(1f, 1f), .001f)
    }

    @Test fun offCenterMasksAndFadesDoNotTriggerZoom() {
        assertEquals(1f, frame(6..130, 10..79).zoomFactor, .001f)
        assertEquals(BarVerdict.TOO_DARK, frame(IntRange.EMPTY, IntRange.EMPTY).verdict)
        assertNull(matchingZoom(null, 1.33f))
        assertNull(matchingZoom(1f, 1.33f))
        assertEquals(1.31f, matchingZoom(1.33f, 1.31f)!!, .001f)
    }
}
