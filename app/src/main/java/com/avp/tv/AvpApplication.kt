package com.avp.tv

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import com.avp.tv.data.db.AvpDatabase
import com.avp.tv.data.iptv.ChannelLogoCache
import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.network.LanDiscoveryManager
import com.avp.tv.data.network.LibVlcBrowser
import com.avp.tv.data.network.NetworkRepository
import com.avp.tv.data.network.SmbBrowser
import com.avp.tv.data.prefs.SettingsRepository
import com.avp.tv.i18n.AppLanguage
import com.avp.tv.i18n.Strings
import com.avp.tv.player.PlayerWarmUp

class AvpApplication : Application() {

    private val smbBrowser: SmbBrowser by lazy { SmbBrowser() }
    private val libVlcBrowser: LibVlcBrowser by lazy { LibVlcBrowser(this) }

    val database: AvpDatabase by lazy { AvpDatabase.getInstance(this) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val networkRepository: NetworkRepository by lazy {
        NetworkRepository(smbBrowser = smbBrowser, libVlcBrowser = libVlcBrowser)
    }
    val lanDiscoveryManager: LanDiscoveryManager by lazy {
        LanDiscoveryManager(this) { libVlcBrowser.getLibVlc() }
    }
    val iptvRepository: IptvRepository by lazy { IptvRepository(this) }

    override fun attachBaseContext(base: Context) {
        val localized = AppLanguage.wrap(base)
        super.attachBaseContext(localized)
        Strings.init(localized)
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        PlayerWarmUp.start(this)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            // Debug builds only: flag disk/network work on the main thread (a common cause of stutter).
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectActivityLeaks().penaltyLog().build()
            )
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ChannelLogoCache.trimMemory(level)
        iptvRepository.trimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            networkRepository.directoryCache.clear()
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        lanDiscoveryManager.stopDiscovery()
        networkRepository.close()
    }
}
