package com.avp.tv

import android.view.KeyEvent
import com.avp.tv.player.GuideButton
import com.avp.tv.player.HeldKey
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avp.tv.i18n.AppLanguage
import com.avp.tv.i18n.Strings
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.theme.AvpTheme
import com.avp.tv.ui.theme.LocalHighContrast
import com.avp.tv.ui.theme.LocalModernUi

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        val localized = AppLanguage.wrap(newBase)
        Strings.init(localized)
        super.attachBaseContext(localized)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Leave tablet orientation to the window manager, including in freeform windows.
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        setContent {
            val preferences by viewModel.settings.collectAsStateWithLifecycle()
            val density = LocalDensity.current
            val scale = preferences.interfaceScale / 100f
            CompositionLocalProvider(
                LocalHighContrast provides preferences.highContrast,
                LocalModernUi provides preferences.modernLayout,
                LocalDensity provides Density(density.density * scale, density.fontScale)
            ) {
                AvpTheme { AvpRootApp(viewModel = viewModel) }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = HeldKey.swallows(event) || super.dispatchKeyEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        GuideButton.handle(intent)
    }

    override fun onResume() {
        super.onResume()
        GuideButton.claim(this)
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopLanDiscovery()
        viewModel.stopIndexing()
        viewModel.lockAppIfProtected()
    }
}
