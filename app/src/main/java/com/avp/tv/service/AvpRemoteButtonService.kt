package com.avp.tv.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.avp.tv.AvpApplication
import com.avp.tv.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val REMOTE_TAG = "AVP_REMOTE"

/**
 * Lightweight Accessibility Service that lets the remote's Netflix button launch AVP.
 * - On Sony Android TV: intercepts KEYCODE_BUTTON_1 directly AND redirects com.netflix.ninja launches.
 * - On Amazon Fire TV: detects com.netflix.ninja (or Fire TV Appstore Netflix prompt) and immediately launches AVP.
 * Controlled live by the "Netflix Button Opens AVP" toggle in AVP Settings.
 */
class AvpRemoteButtonService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var netflixLaunchEnabled: Boolean = true

    @Volatile
    private var lastLaunchMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(REMOTE_TAG, "AvpRemoteButtonService connected")
        val app = application as? AvpApplication ?: return
        serviceScope.launch {
            app.settingsRepository.settingsFlow.collect { settings ->
                netflixLaunchEnabled = settings.netflixButtonLaunchAvp
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!netflixLaunchEnabled) return false

        // KEYCODE_BUTTON_1 (188) = generic Android TV Netflix button
        // KEYCODE_BUTTON_4 (191) = Sony Bravia Netflix button
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_1 || event.keyCode == KeyEvent.KEYCODE_BUTTON_4) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                Log.d(REMOTE_TAG, "Intercepted Netflix button (keyCode=${event.keyCode}) -> launching AVP")
                launchAvp()
            }
            return true
        }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!netflixLaunchEnabled || event == null) return

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val isNetflixPackage = pkg == "com.netflix.ninja" || pkg == "com.netflix.mediaclient"
                val isFireTvNetflixStore = pkg == "com.amazon.venezia" && (
                    event.contentDescription?.toString()?.contains("netflix", ignoreCase = true) == true ||
                        event.text.any { it?.toString()?.contains("netflix", ignoreCase = true) == true }
                    )

                if (isNetflixPackage || isFireTvNetflixStore) {
                    Log.d(REMOTE_TAG, "Detected Netflix launch ($pkg) -> redirecting to AVP")
                    launchAvp()
                }
            }

            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                // On Sony Bravia TVs, when Netflix is disabled, pressing the Netflix button
                // triggers a toast from com.sony.dtv.sonyvendorservice: "Feature not available because this app is disabled"
                if (pkg == "com.sony.dtv.sonyvendorservice") {
                    val toastText = event.text.joinToString(" ") { it?.toString().orEmpty() }
                    if (toastText.contains("disabled", ignoreCase = true) ||
                        toastText.contains("not available", ignoreCase = true)
                    ) {
                        Log.d(REMOTE_TAG, "Detected Sony disabled-Netflix button toast -> launching AVP")
                        launchAvp()
                    }
                }
            }
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun launchAvp() {
        val now = System.currentTimeMillis()
        if (now - lastLaunchMs < 900L) return
        lastLaunchMs = now

        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        runCatching { startActivity(intent) }
            .onFailure { Log.w(REMOTE_TAG, "Failed to launch AVP: ${it.message}") }
    }

    companion object {
        fun isServiceEnabled(context: Context): Boolean {
            return runCatching {
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
                val expected = ComponentName(context, AvpRemoteButtonService::class.java).flattenToString()
                val shortExpected = ComponentName(context, AvpRemoteButtonService::class.java).flattenToShortString()
                enabled.contains(expected, ignoreCase = true) || enabled.contains(shortExpected, ignoreCase = true)
            }.getOrDefault(false)
        }
    }
}
