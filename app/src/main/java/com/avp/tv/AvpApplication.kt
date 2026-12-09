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
        database = AvpDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        val smbBrowser = SmbBrowser()
        networkRepository = NetworkRepository(
            smbBrowser = smbBrowser,
            libVlcBrowser = LibVlcBrowser(this)
        )
        lanDiscoveryManager = LanDiscoveryManager(this)
        iptvRepository = IptvRepository(this)
        multiTvSyncManager = MultiTvSyncManager(
            db = database,
            settingsRepo = settingsRepository,
            smbBrowser = smbBrowser,
            journalFile = java.io.File(filesDir, "avp_sync_journal.json")
        )
    }

    override fun onTerminate() {
        super.onTerminate()
        lanDiscoveryManager.stopDiscovery()
        networkRepository.close()
    }
}
