package com.avp.tv.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * The TV button on Fire TV remotes. Fire OS never shows apps the press: it opens a link that normally
 * belongs to Amazon's guide. AVP takes the link over while that guide is disabled on the device.
 */
internal object GuideButton {
    private const val AMAZON_GUIDE = "com.amazon.tv.livetv"

    private val _presses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Collected by the player while a live channel fills the screen. */
    val presses: SharedFlow<Unit> = _presses

    fun handle(intent: Intent) {
        if (intent.data?.scheme == "livetv") _presses.tryEmit(Unit)
    }

    /** With two apps answering the link Fire OS would ask which one to use, so AVP steps back if Amazon's returns. */
    fun claim(context: Context) {
        val packages = context.packageManager
        val taken = runCatching { packages.getApplicationInfo(AMAZON_GUIDE, 0).enabled }.getOrDefault(false)
        val link = ComponentName(context.packageName, "com.avp.tv.GuideButtonLink")
        val state = if (taken) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        if (packages.getComponentEnabledSetting(link) != state) {
            packages.setComponentEnabledSetting(link, state, PackageManager.DONT_KILL_APP)
        }
    }
}
