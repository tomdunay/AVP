package com.avp.tv

import android.app.Application
import com.avp.tv.data.db.AvpDatabase
import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.network.LanDiscoveryManager
import com.avp.tv.data.network.LibVlcBrowser
import com.avp.tv.data.network.NetworkRepository
import com.avp.tv.data.network.SmbBrowser
import com.avp.tv.data.prefs.SettingsRepository
import com.avp.tv.data.sync.MultiTvSyncManager

class AvpApplication : Application() {

    lateinit var database: AvpDatabase
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var networkRepository: NetworkRepository
        private set

    lateinit var lanDiscoveryManager: LanDiscoveryManager
        private set

    lateinit var iptvRepository: IptvRepository
        private set

    lateinit var multiTvSyncManager: MultiTvSyncManager
        private set

    override fun attachBaseContext(base: android.content.Context) {
        val localized = com.avp.tv.i18n.AppLanguage.wrap(base)
        super.attachBaseContext(localized)
        com.avp.tv.i18n.Strings.init(localized)
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            // Debug builds only: flag disk/network work on the main thread (a common cause of stutter).
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
            )
            android.os.StrictMode.setVmPolicy(
                android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectActivityLeaks().penaltyLog().build()
            )
        }
        database = AvpDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        val smbBrowser = SmbBrowser()
        val libVlcBrowser = LibVlcBrowser(this)
        networkRepository = NetworkRepository(
            smbBrowser = smbBrowser,
            libVlcBrowser = libVlcBrowser
        )
        lanDiscoveryManager = LanDiscoveryManager(this) { libVlcBrowser.getLibVlc() }
        iptvRepository = IptvRepository(this)
        multiTvSyncManager = MultiTvSyncManager(
            db = database,
            settingsRepo = settingsRepository,
            smbBrowser = smbBrowser,
            journalFile = java.io.File(filesDir, "avp_sync_journal.json")
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.avp.tv.data.iptv.ChannelLogoCache.trimMemory(level)
    }

    override fun onTerminate() {
        super.onTerminate()
        lanDiscoveryManager.stopDiscovery()
        networkRepository.close()
    }
}
