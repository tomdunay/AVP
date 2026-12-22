package com.avp.tv

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Small on-device crash log, so a crash on a TV can be read later without having had adb attached:
 * `adb shell cat /sdcard/Android/data/com.avp.tv/files/crash_log.txt`
 *
 * - Java/Kotlin crashes are written by an uncaught-exception handler (then passed on as usual).
 * - Native crashes (inside LibVLC) and ANRs can't be caught in-process, so on the next start we read
 *   the system's record of how the previous process died (Android 11+) and log that, together with
 *   the stream that was playing at the time.
 */
object CrashLog {
    private const val TAG = "AvpCrashLog"
    private const val FILE_NAME = "crash_log.txt"
    private const val MAX_BYTES = 64 * 1024
    private const val PREFS = "avp_crash_log"
    private const val KEY_LAST_STREAM = "last_stream"
    private const val KEY_LAST_EXIT_TS = "last_exit_ts"

    @Volatile private var appContext: Context? = null
    @Volatile private var lastNotedUri: String? = null
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "avp-crashlog-io").apply { isDaemon = true }
    }

    fun install(context: Context) {
        val app = context.applicationContext
        appContext = app
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                append(app, "JAVA CRASH on thread '${thread.name}'\nstream: ${lastStream(app)}\n$sw")
            }
            previous?.uncaughtException(thread, error)
        }
        ioExecutor.execute { runCatching { logPreviousExit(app) } }
    }

    /** Remember what is playing off the main thread so a native crash can be tied to a stream without QueuedWork stalls. */
    fun notePlaying(uri: String?) {
        val clean = sanitize(uri)
        if (clean == lastNotedUri) return
        lastNotedUri = clean
        val ctx = appContext ?: return
        runCatching {
            ioExecutor.execute {
                runCatching {
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) { putString(KEY_LAST_STREAM, clean) }
                }
            }
        }
    }

    private fun lastStream(ctx: Context): String =
        sanitize(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_STREAM, null)) ?: "(none)"

    /** SMB/FTP URLs can embed credentials in the user-info section; never persist those. */
    private fun sanitize(uri: String?): String? = uri?.replace(Regex("(://)[^/@]+@")) { it.groupValues[1] }

    private fun logPreviousExit(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seenTs = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
        val exits = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5)
            .filter { it.timestamp > seenTs }
        if (exits.isEmpty()) return
        prefs.edit { putLong(KEY_LAST_EXIT_TS, exits.maxOf { it.timestamp }) }
        // Only the most recent exit can be tied to the remembered stream.
        exits.sortedBy { it.timestamp }.forEachIndexed { i, exit ->
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE CRASH"
                ApplicationExitInfo.REASON_ANR -> "ANR (app froze)"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "KILLED FOR LOW MEMORY"
                else -> return@forEachIndexed // normal exits, user swipes, Java crashes (logged above)
            }
            val stream = if (i == exits.lastIndex) lastStream(ctx) else "(unknown)"
            val detail = exit.description ?: ""
            append(ctx, "$kind at ${stamp(exit.timestamp)}\nstream: $stream\n$detail")
        }
    }

    @Synchronized
    private fun append(ctx: Context, entry: String) {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val file = File(dir, FILE_NAME)
        runCatching {
            if (file.exists() && file.length() > MAX_BYTES) {
                // Keep the newest half
                val text = file.readText()
                file.writeText(text.takeLast(MAX_BYTES / 2))
            }
            file.appendText("==== ${stamp(System.currentTimeMillis())} ====\n$entry\n\n")
        }.onFailure { Log.w(TAG, "could not write crash log", it) }
    }

    private fun stamp(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))
}
