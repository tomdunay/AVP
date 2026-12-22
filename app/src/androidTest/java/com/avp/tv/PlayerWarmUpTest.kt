package com.avp.tv

import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.player.PlayerWarmUp
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test

class PlayerWarmUpTest {
    /** Needs no screen: the font list is built once, then remembered. */
    @Test fun buildsFontListOnce() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val prefs = context.getSharedPreferences("player_warmup", 0)
        prefs.edit().clear().commit()
        fun timed(): Long { val t = SystemClock.elapsedRealtime(); PlayerWarmUp.run(context); return SystemClock.elapsedRealtime() - t }
        val first = timed()
        assertNotNull(prefs.getString("fonts", null))
        val again = timed()
        ins.sendStatus(2, Bundle().apply { putString("stream", "AVPWARM first=$first again=$again\n") })
        assertTrue("took $again ms", again < 500)
    }
}
