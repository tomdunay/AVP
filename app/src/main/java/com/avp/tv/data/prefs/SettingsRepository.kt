package com.avp.tv.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.avp.tv.data.model.ColorPreset
import androidx.compose.runtime.Immutable
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.avpDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "avp_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Immutable
data class AppSettings(
    val hwDecodingMode: HwDecodingMode = HwDecodingMode.AUTO,
    val networkCacheMs: Int = 1500,
    val iptvBufferMs: Int = 2500,
    val autoLowerBitrate: Boolean = true,
    val audioPassthrough: Boolean = false,
    val skipIntervalSeconds: Int = 10,
    val resumeMode: ResumeMode = ResumeMode.AUTO,
    val autoPlayNext: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val subtitleLanguage: String = "eng",
    val subtitleSizeSp: Int = 22,
    val subtitleBackgroundOpacity: Int = 60,
    val defaultViewMode: ViewMode = ViewMode.LIST,
    val defaultSortOrder: SortOrder = SortOrder.NAME_ASC,
    val showHiddenFiles: Boolean = false,
    val showAlphabetOverlay: Boolean = true,
    val sharpeningLevel: SharpeningLevel = SharpeningLevel.OFF,
    val debandingEnabled: Boolean = false,
    val colorPreset: ColorPreset = ColorPreset.STANDARD,
    val deinterlaceMode: DeinterlaceMode = DeinterlaceMode.AUTO,
    val autoFrameRateMatch: Boolean = false,
    val passwordProtectEnabled: Boolean = false,
    val appPassword: String = "",
    val passwordUpdatedAtMs: Long = 0L,
    val customIptvUrls: Set<String> = emptySet(),
    val pinnedIptvCountries: Set<String> = emptySet(),
    val pinnedIptvChannels: Set<String> = emptySet(),
    val hiddenIptvChannels: Set<String> = emptySet(),
    val syncEnabled: Boolean = false,
    val syncServerId: Long = -1L,
    val syncFolderPath: String = "",
    val lastSyncMs: Long = 0L,
    val iptvChannelGridView: Boolean = false,
    val customStartScreenEnabled: Boolean = false,
    val customStartScreen: String = "NETWORK",
    val navRailHidden: Boolean = false
) {
    val activeEnhancementCount: Int
        get() {
            var count = 0
            if (sharpeningLevel != SharpeningLevel.OFF) count++
            if (debandingEnabled) count++
            if (colorPreset != ColorPreset.STANDARD) count++
            if (deinterlaceMode == DeinterlaceMode.ON) count++
            if (autoFrameRateMatch) count++
            return count
        }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val HW_DECODING = stringPreferencesKey("hw_decoding")
        val NETWORK_CACHE_MS = intPreferencesKey("network_cache_ms")
        val IPTV_BUFFER_MS = intPreferencesKey("iptv_buffer_ms")
        val AUTO_LOWER_BITRATE = booleanPreferencesKey("auto_lower_bitrate")
        val AUDIO_PASSTHROUGH = booleanPreferencesKey("audio_passthrough")
        val SKIP_INTERVAL = intPreferencesKey("skip_interval")
        val RESUME_MODE = stringPreferencesKey("resume_mode")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val DEFAULT_SPEED = floatPreferencesKey("default_speed")
        val SUBTITLE_LANG = stringPreferencesKey("subtitle_lang")
        val SUBTITLE_SIZE = intPreferencesKey("subtitle_size")
        val SUBTITLE_BG_OPACITY = intPreferencesKey("subtitle_bg_opacity")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden")
        val SHOW_ALPHABET_OVERLAY = booleanPreferencesKey("show_alphabet_overlay")
        val SHARPENING = stringPreferencesKey("enh_sharpening")
        val DEBANDING = booleanPreferencesKey("enh_debanding")
        val COLOR_PRESET = stringPreferencesKey("enh_color_preset")
        val DEINTERLACE = stringPreferencesKey("enh_deinterlace")
        val AUTO_FPS = booleanPreferencesKey("enh_auto_fps")
        val PASSWORD_ENABLED = booleanPreferencesKey("sec_password_enabled")
        val APP_PASSWORD = stringPreferencesKey("sec_app_password")
        val PASSWORD_UPDATED_AT_MS = longPreferencesKey("sec_password_updated_at_ms")
        val CUSTOM_IPTV_URLS = stringSetPreferencesKey("iptv_custom_urls")
        val PINNED_IPTV_COUNTRIES = stringSetPreferencesKey("iptv_pinned_countries")
        val PINNED_IPTV_CHANNELS = stringSetPreferencesKey("iptv_pinned_channels")
        val HIDDEN_IPTV_CHANNELS = stringSetPreferencesKey("iptv_hidden_channels")
        val SYNC_ENABLED = booleanPreferencesKey("sync_enabled")
        val SYNC_SERVER_ID = longPreferencesKey("sync_server_id")
        val SYNC_FOLDER_PATH = stringPreferencesKey("sync_folder_path")
        val LAST_SYNC_MS = longPreferencesKey("sync_last_ms")
        val IPTV_CHANNEL_GRID_VIEW = booleanPreferencesKey("iptv_channel_grid_view")
        val CUSTOM_START_SCREEN_ENABLED = booleanPreferencesKey("startup_custom_enabled")
        val CUSTOM_START_SCREEN = stringPreferencesKey("startup_custom_screen")
        val NAV_RAIL_HIDDEN = booleanPreferencesKey("ui_nav_rail_hidden")
    }

    val settingsFlow: Flow<AppSettings> = context.avpDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
        AppSettings(
            hwDecodingMode = HwDecodingMode.fromName(prefs[Keys.HW_DECODING] ?: HwDecodingMode.AUTO.name),
            networkCacheMs = prefs[Keys.NETWORK_CACHE_MS] ?: 1500,
            iptvBufferMs = prefs[Keys.IPTV_BUFFER_MS] ?: 2500,
            autoLowerBitrate = prefs[Keys.AUTO_LOWER_BITRATE] ?: true,
            audioPassthrough = prefs[Keys.AUDIO_PASSTHROUGH] ?: false,
            skipIntervalSeconds = prefs[Keys.SKIP_INTERVAL] ?: 10,
            resumeMode = ResumeMode.fromName(prefs[Keys.RESUME_MODE] ?: ResumeMode.AUTO.name),
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_SPEED] ?: 1.0f,
            subtitleLanguage = prefs[Keys.SUBTITLE_LANG] ?: "eng",
            subtitleSizeSp = prefs[Keys.SUBTITLE_SIZE] ?: 22,
            subtitleBackgroundOpacity = prefs[Keys.SUBTITLE_BG_OPACITY] ?: 60,
            defaultViewMode = ViewMode.fromName(prefs[Keys.VIEW_MODE] ?: ViewMode.LIST.name),
            defaultSortOrder = SortOrder.fromName(prefs[Keys.SORT_ORDER] ?: SortOrder.NAME_ASC.name),
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
            showAlphabetOverlay = prefs[Keys.SHOW_ALPHABET_OVERLAY] ?: true,
            sharpeningLevel = SharpeningLevel.fromName(prefs[Keys.SHARPENING] ?: SharpeningLevel.OFF.name),
            debandingEnabled = prefs[Keys.DEBANDING] ?: false,
            colorPreset = ColorPreset.fromName(prefs[Keys.COLOR_PRESET] ?: ColorPreset.STANDARD.name),
            deinterlaceMode = DeinterlaceMode.fromName(prefs[Keys.DEINTERLACE] ?: DeinterlaceMode.AUTO.name),
            autoFrameRateMatch = prefs[Keys.AUTO_FPS] ?: false,
            passwordProtectEnabled = prefs[Keys.PASSWORD_ENABLED] ?: false,
            appPassword = prefs[Keys.APP_PASSWORD] ?: "",
            passwordUpdatedAtMs = prefs[Keys.PASSWORD_UPDATED_AT_MS] ?: 0L,
            customIptvUrls = prefs[Keys.CUSTOM_IPTV_URLS] ?: emptySet(),
            pinnedIptvCountries = prefs[Keys.PINNED_IPTV_COUNTRIES] ?: emptySet(),
            pinnedIptvChannels = prefs[Keys.PINNED_IPTV_CHANNELS] ?: emptySet(),
            hiddenIptvChannels = prefs[Keys.HIDDEN_IPTV_CHANNELS] ?: emptySet(),
            syncEnabled = prefs[Keys.SYNC_ENABLED] ?: false,
            syncServerId = prefs[Keys.SYNC_SERVER_ID] ?: -1L,
            syncFolderPath = prefs[Keys.SYNC_FOLDER_PATH] ?: "",
            lastSyncMs = prefs[Keys.LAST_SYNC_MS] ?: 0L,
            iptvChannelGridView = prefs[Keys.IPTV_CHANNEL_GRID_VIEW] ?: false,
            customStartScreenEnabled = prefs[Keys.CUSTOM_START_SCREEN_ENABLED] ?: false,
            customStartScreen = prefs[Keys.CUSTOM_START_SCREEN] ?: "NETWORK",
            navRailHidden = prefs[Keys.NAV_RAIL_HIDDEN] ?: false
        )
    }

    suspend fun setHwDecodingMode(mode: HwDecodingMode) {
        context.avpDataStore.edit { it[Keys.HW_DECODING] = mode.name }
    }

    suspend fun setNetworkCacheMs(ms: Int) {
        context.avpDataStore.edit { it[Keys.NETWORK_CACHE_MS] = ms.coerceIn(300, 10000) }
    }

    suspend fun setAutoLowerBitrate(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.AUTO_LOWER_BITRATE] = enabled }
    }

    suspend fun setIptvBufferMs(ms: Int) {
        context.avpDataStore.edit { it[Keys.IPTV_BUFFER_MS] = ms.coerceIn(1500, 15000) }
    }

    suspend fun setAudioPassthrough(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.AUDIO_PASSTHROUGH] = enabled }
    }

    suspend fun setSkipIntervalSeconds(seconds: Int) {
        context.avpDataStore.edit { it[Keys.SKIP_INTERVAL] = seconds }
    }

    suspend fun setResumeMode(mode: ResumeMode) {
        context.avpDataStore.edit { it[Keys.RESUME_MODE] = mode.name }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setDefaultViewMode(mode: ViewMode) {
        context.avpDataStore.edit { it[Keys.VIEW_MODE] = mode.name }
    }

    suspend fun setDefaultSortOrder(order: SortOrder) {
        context.avpDataStore.edit { it[Keys.SORT_ORDER] = order.name }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        context.avpDataStore.edit { it[Keys.SHOW_HIDDEN] = show }
    }

    suspend fun setShowAlphabetOverlay(show: Boolean) {
        context.avpDataStore.edit { it[Keys.SHOW_ALPHABET_OVERLAY] = show }
    }

    suspend fun setSharpeningLevel(level: SharpeningLevel) {
        context.avpDataStore.edit { it[Keys.SHARPENING] = level.name }
    }

    suspend fun setDebandingEnabled(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.DEBANDING] = enabled }
    }

    suspend fun setColorPreset(preset: ColorPreset) {
        context.avpDataStore.edit { it[Keys.COLOR_PRESET] = preset.name }
    }

    suspend fun setDeinterlaceMode(mode: DeinterlaceMode) {
        context.avpDataStore.edit { it[Keys.DEINTERLACE] = mode.name }
    }

    suspend fun setAutoFrameRateMatch(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.AUTO_FPS] = enabled }
    }

    suspend fun setPasswordProtectEnabled(enabled: Boolean) {
        context.avpDataStore.edit {
            it[Keys.PASSWORD_ENABLED] = enabled
            it[Keys.PASSWORD_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }

    suspend fun setAppPassword(password: String) {
        context.avpDataStore.edit {
            it[Keys.APP_PASSWORD] = password
            it[Keys.PASSWORD_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }

    suspend fun applySyncedPassword(enabled: Boolean, password: String, updatedAtMs: Long) {
        context.avpDataStore.edit {
            it[Keys.PASSWORD_ENABLED] = enabled
            it[Keys.APP_PASSWORD] = password
            it[Keys.PASSWORD_UPDATED_AT_MS] = updatedAtMs
        }
    }

    suspend fun addCustomIptvUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        context.avpDataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_IPTV_URLS] ?: emptySet()
            prefs[Keys.CUSTOM_IPTV_URLS] = current + clean
        }
    }

    suspend fun togglePinnedIptvCountry(country: String): Boolean {
        var nowPinned = false
        context.avpDataStore.edit { prefs ->
            val current = prefs[Keys.PINNED_IPTV_COUNTRIES] ?: emptySet()
            if (country in current) {
                prefs[Keys.PINNED_IPTV_COUNTRIES] = current - country
                nowPinned = false
            } else {
                prefs[Keys.PINNED_IPTV_COUNTRIES] = current + country
                nowPinned = true
            }
        }
        return nowPinned
    }

    suspend fun togglePinnedIptvChannel(streamUrl: String): Boolean {
        var nowPinned = false
        context.avpDataStore.edit { prefs ->
            val current = prefs[Keys.PINNED_IPTV_CHANNELS] ?: emptySet()
            if (streamUrl in current) {
                prefs[Keys.PINNED_IPTV_CHANNELS] = current - streamUrl
                nowPinned = false
            } else {
                prefs[Keys.PINNED_IPTV_CHANNELS] = current + streamUrl
                nowPinned = true
            }
        }
        return nowPinned
    }

    suspend fun toggleHiddenIptvChannel(streamUrl: String): Boolean {
        var nowHidden = false
        context.avpDataStore.edit { prefs ->
            val current = prefs[Keys.HIDDEN_IPTV_CHANNELS] ?: emptySet()
            if (streamUrl in current) {
                prefs[Keys.HIDDEN_IPTV_CHANNELS] = current - streamUrl
                nowHidden = false
            } else {
                prefs[Keys.HIDDEN_IPTV_CHANNELS] = current + streamUrl
                nowHidden = true
            }
        }
        return nowHidden
    }

    suspend fun hideIptvChannels(streamUrls: Collection<String>) {
        if (streamUrls.isEmpty()) return
        context.avpDataStore.edit { prefs ->
            val current = prefs[Keys.HIDDEN_IPTV_CHANNELS] ?: emptySet()
            prefs[Keys.HIDDEN_IPTV_CHANNELS] = current + streamUrls
        }
    }

    /** Clears all hidden channels and returns the ones that were hidden. */
    suspend fun unhideAllIptvChannels(): Set<String> {
        var previous: Set<String> = emptySet()
        context.avpDataStore.edit {
            previous = it[Keys.HIDDEN_IPTV_CHANNELS] ?: emptySet()
            it[Keys.HIDDEN_IPTV_CHANNELS] = emptySet()
        }
        return previous
    }

    suspend fun setSyncEnabled(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.SYNC_ENABLED] = enabled }
    }

    suspend fun setSyncTarget(serverId: Long, folderPath: String) {
        context.avpDataStore.edit {
            it[Keys.SYNC_SERVER_ID] = serverId
            it[Keys.SYNC_FOLDER_PATH] = folderPath.trim().trim('/', '\\')
        }
    }

    suspend fun setLastSyncMs(ms: Long) {
        context.avpDataStore.edit { it[Keys.LAST_SYNC_MS] = ms }
    }

    suspend fun applySyncedSets(
        pinnedCountries: Set<String>,
        pinnedChannels: Set<String>,
        hiddenChannels: Set<String>,
        customIptvUrls: Set<String>
    ) {
        context.avpDataStore.edit {
            it[Keys.PINNED_IPTV_COUNTRIES] = pinnedCountries
            it[Keys.PINNED_IPTV_CHANNELS] = pinnedChannels
            it[Keys.HIDDEN_IPTV_CHANNELS] = hiddenChannels
            it[Keys.CUSTOM_IPTV_URLS] = customIptvUrls
        }
    }

    suspend fun setIptvChannelGridView(isGrid: Boolean) {
        context.avpDataStore.edit { it[Keys.IPTV_CHANNEL_GRID_VIEW] = isGrid }
    }

    suspend fun setCustomStartScreenEnabled(enabled: Boolean) {
        context.avpDataStore.edit { it[Keys.CUSTOM_START_SCREEN_ENABLED] = enabled }
    }

    suspend fun setCustomStartScreen(sectionName: String) {
        context.avpDataStore.edit { it[Keys.CUSTOM_START_SCREEN] = sectionName }
    }

    suspend fun setNavRailHidden(hidden: Boolean) {
        context.avpDataStore.edit { it[Keys.NAV_RAIL_HIDDEN] = hidden }
    }

    suspend fun resetEnhancements() {
        context.avpDataStore.edit {
            it[Keys.SHARPENING] = SharpeningLevel.OFF.name
            it[Keys.DEBANDING] = false
            it[Keys.COLOR_PRESET] = ColorPreset.STANDARD.name
            it[Keys.DEINTERLACE] = DeinterlaceMode.AUTO.name
            it[Keys.AUTO_FPS] = false
        }
    }
}
