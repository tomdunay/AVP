package com.avp.tv

import android.app.Application
import com.avp.tv.data.db.AvpDatabase
import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.network.LanDiscoveryManager
import com.avp.tv.data.network.LibVlcBrowser
import com.avp.tv.data.network.NetworkRepository
import com.avp.tv.data.network.SmbBrowser
import com.avp.tv.data.prefs.SettingsRepository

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

    override fun onCreate() {
        super.onCreate()
        database = AvpDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        networkRepository = NetworkRepository(
            smbBrowser = SmbBrowser(),
            libVlcBrowser = LibVlcBrowser(this)
        )
        lanDiscoveryManager = LanDiscoveryManager(this)
        iptvRepository = IptvRepository(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        lanDiscoveryManager.stopDiscovery()
        networkRepository.close()
    }
}
