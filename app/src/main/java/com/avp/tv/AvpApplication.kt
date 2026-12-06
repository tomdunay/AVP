package com.avp.tv

import android.app.Application
import com.avp.tv.data.db.AvpDatabase
import com.avp.tv.data.iptv.EpgRepository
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

    lateinit var epgRepository: EpgRepository
        private set

    lateinit var multiTvSyncManager: MultiTvSyncManager
        private set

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
        epgRepository = EpgRepository(this)
        multiTvSyncManager = MultiTvSyncManager(
            db = database,
            settingsRepo = settingsRepository,
            smbBrowser = smbBrowser
        )
    }

    override fun onTerminate() {
        super.onTerminate()
        lanDiscoveryManager.stopDiscovery()
        networkRepository.close()
    }
}
