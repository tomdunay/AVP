package com.avp.tv.player

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import org.videolan.libvlc.LibVLC

/**
 * Gets the player's slow one-time work out of the way before the first video. LibVLC otherwise loads
 * its libraries on the UI thread and lists every system font before showing a picture, which took
 * 40 seconds on a Fire TV Stick with 310 fonts.
 */
internal object PlayerWarmUp {
    private const val START_DELAY_MS = 4000L

    fun start(context: Context) {
        val app = context.applicationContext
        Thread({
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                // Let the first screen finish drawing.
                Thread.sleep(START_DELAY_MS)
                run(app)
            }.onFailure { Log.w("AVP_WARMUP", "skipped", it) }
        }, "avp-player-warmup").apply { isDaemon = true }.start()
    }

    fun run(app: Context) {
        LibVLC.loadLibraries()
        val prefs = app.getSharedPreferences("player_warmup", Context.MODE_PRIVATE)
        // The list survives app updates; a system update can change the fonts.
        val wanted = LibVLC.FONT_CONFIG_VERSION.toString() + "|" + Build.FINGERPRINT
        if (prefs.getString("fonts", null) == wanted) return
        val started = SystemClock.elapsedRealtime()
        val vlc = LibVLC(app, arrayListOf<String>())
        val built = try { vlc.buildFontCache() } finally { vlc.release() }
        Log.i("AVP_WARMUP", "font list built=$built ms=${SystemClock.elapsedRealtime() - started}")
        if (built) prefs.edit { putString("fonts", wanted) }
    }
}
