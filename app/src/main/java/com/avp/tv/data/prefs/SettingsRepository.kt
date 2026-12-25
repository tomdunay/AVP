package com.avp.tv.data.prefs

import com.avp.tv.data.iptv.ChannelWatch
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import com.avp.tv.data.model.enumByName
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
    val showBitstreamSelector: Boolean = false,
    val audioPassthrough: Boolean = false,
    val skipIntervalSeconds: Int = 10,
    val resumeMode: ResumeMode = ResumeMode.AUTO,
    val skipIntro: Boolean = true,
    val learnIntros: Boolean = false,
    val autoPlayNext: Boolean = true,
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
    val customIptvUrls: Set<String> = emptySet(),
    val pinnedIptvCountries: Set<String> = emptySet(),
    val pinnedIptvChannels: Set<String> = emptySet(),
    val hiddenIptvChannels: Set<String> = emptySet(),
    val iptvChannelGridView: Boolean = false,
    val customStartScreenEnabled: Boolean = false,
    val customStartScreen: String = "NETWORK",
    val folderLayouts: Set<String> = emptySet(),
    val interfaceScale: Int = 100,
    val highContrast: Boolean = false,
    val navRailHidden: Boolean = false,
    val hiddenSections: Set<String> = emptySet(),
    /** Home, Live TV and Library along the top, instead of the menu on the left. */
    val modernLayout: Boolean = true,
    val smartChannelSort: Boolean = true,
    /** Televisions only: the highlighted channel plays small and muted in a corner. */
    val channelPreview: Boolean = true,
    val startOnLastChannel: Boolean = false,
    val channelWatch: Map<String, ChannelWatch> = emptyMap()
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

/** Stores one setting as-is; implemented by the view model for the Settings screen. */
interface PrefWriter {
    fun <T> setPref(key: Preferences.Key<T>, value: T)
}

class SettingsRepository(private val context: Context) {

    object Keys {
        val HW_DECODING = stringPreferencesKey("hw_decoding")
        val NETWORK_CACHE_MS = intPreferencesKey("network_cache_ms")
        val IPTV_BUFFER_MS = intPreferencesKey("iptv_buffer_ms")
        val AUTO_LOWER_BITRATE = booleanPreferencesKey("auto_lower_bitrate")
        val SHOW_BITSTREAM_SELECTOR = booleanPreferencesKey("show_bitstream_selector")
        val AUDIO_PASSTHROUGH = booleanPreferencesKey("audio_passthrough")
        val SKIP_INTERVAL = intPreferencesKey("skip_interval")
        val RESUME_MODE = stringPreferencesKey("resume_mode")
        val SKIP_INTRO = booleanPreferencesKey("skip_intro")
        val LEARN_INTROS = booleanPreferencesKey("learn_intros")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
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
        val CUSTOM_IPTV_URLS = stringSetPreferencesKey("iptv_custom_urls")
        val PINNED_IPTV_COUNTRIES = stringSetPreferencesKey("iptv_pinned_countries")
        val PINNED_IPTV_CHANNELS = stringSetPreferencesKey("iptv_pinned_channels")
        val HIDDEN_IPTV_CHANNELS = stringSetPreferencesKey("iptv_hidden_channels")
        val IPTV_CHANNEL_GRID_VIEW = booleanPreferencesKey("iptv_channel_grid_view")
        val CUSTOM_START_SCREEN_ENABLED = booleanPreferencesKey("startup_custom_enabled")
        val CUSTOM_START_SCREEN = stringPreferencesKey("startup_custom_screen")
        val FOLDER_LAYOUTS = stringSetPreferencesKey("folder_layouts")
        val INTERFACE_SCALE = intPreferencesKey("interface_scale")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val HIDDEN_SECTIONS = stringSetPreferencesKey("ui_hidden_sections")
        val SMART_CHANNEL_SORT = booleanPreferencesKey("iptv_smart_channel_sort")
        val CHANNEL_PREVIEW = booleanPreferencesKey("iptv_channel_preview")
        val START_ON_LAST_CHANNEL = booleanPreferencesKey("startup_last_channel")
        val CHANNEL_WATCH = stringPreferencesKey("iptv_channel_watch")
        val MODERN_LAYOUT = booleanPreferencesKey("ui_modern_layout")
        val NAV_RAIL_HIDDEN = booleanPreferencesKey("ui_nav_rail_hidden")
    }

    val settingsFlow: Flow<AppSettings> = context.avpDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
            AppSettings(
                hwDecodingMode = enumByName(prefs[Keys.HW_DECODING], HwDecodingMode.AUTO),
                networkCacheMs = prefs[Keys.NETWORK_CACHE_MS] ?: 1500,
                iptvBufferMs = prefs[Keys.IPTV_BUFFER_MS] ?: 2500,
                autoLowerBitrate = prefs[Keys.AUTO_LOWER_BITRATE] ?: true,
                showBitstreamSelector = prefs[Keys.SHOW_BITSTREAM_SELECTOR] ?: false,
                audioPassthrough = prefs[Keys.AUDIO_PASSTHROUGH] ?: false,
                skipIntervalSeconds = prefs[Keys.SKIP_INTERVAL] ?: 10,
                resumeMode = enumByName(prefs[Keys.RESUME_MODE], ResumeMode.AUTO),
                skipIntro = prefs[Keys.SKIP_INTRO] ?: true,
                learnIntros = prefs[Keys.LEARN_INTROS] ?: false,
                autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
                defaultViewMode = enumByName(prefs[Keys.VIEW_MODE], ViewMode.LIST),
                defaultSortOrder = enumByName(prefs[Keys.SORT_ORDER], SortOrder.NAME_ASC),
                showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
                showAlphabetOverlay = prefs[Keys.SHOW_ALPHABET_OVERLAY] ?: true,
                sharpeningLevel = enumByName(prefs[Keys.SHARPENING], SharpeningLevel.OFF),
                debandingEnabled = prefs[Keys.DEBANDING] ?: false,
                colorPreset = enumByName(prefs[Keys.COLOR_PRESET], ColorPreset.STANDARD),
                deinterlaceMode = enumByName(prefs[Keys.DEINTERLACE], DeinterlaceMode.AUTO),
                autoFrameRateMatch = prefs[Keys.AUTO_FPS] ?: false,
                passwordProtectEnabled = prefs[Keys.PASSWORD_ENABLED] ?: false,
                appPassword = prefs[Keys.APP_PASSWORD] ?: "",
                customIptvUrls = prefs[Keys.CUSTOM_IPTV_URLS] ?: emptySet(),
                pinnedIptvCountries = prefs[Keys.PINNED_IPTV_COUNTRIES] ?: emptySet(),
                pinnedIptvChannels = prefs[Keys.PINNED_IPTV_CHANNELS] ?: emptySet(),
                hiddenIptvChannels = prefs[Keys.HIDDEN_IPTV_CHANNELS] ?: emptySet(),
                iptvChannelGridView = prefs[Keys.IPTV_CHANNEL_GRID_VIEW] ?: false,
                customStartScreenEnabled = prefs[Keys.CUSTOM_START_SCREEN_ENABLED] ?: false,
                customStartScreen = prefs[Keys.CUSTOM_START_SCREEN] ?: "NETWORK",
                folderLayouts = prefs[Keys.FOLDER_LAYOUTS].orEmpty(),
                interfaceScale = (prefs[Keys.INTERFACE_SCALE] ?: 100).coerceIn(90, 120),
                highContrast = prefs[Keys.HIGH_CONTRAST] ?: false,
                hiddenSections = prefs[Keys.HIDDEN_SECTIONS].orEmpty(),
                navRailHidden = prefs[Keys.NAV_RAIL_HIDDEN] ?: false,
                modernLayout = prefs[Keys.MODERN_LAYOUT] ?: true,
                smartChannelSort = prefs[Keys.SMART_CHANNEL_SORT] ?: true,
                channelPreview = prefs[Keys.CHANNEL_PREVIEW] ?: true,
                startOnLastChannel = prefs[Keys.START_ON_LAST_CHANNEL] ?: false,
                channelWatch = ChannelWatch.decode(prefs[Keys.CHANNEL_WATCH])
            )
        }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.avpDataStore.edit { it[key] = value }
    }

    private suspend fun toggleInSet(key: Preferences.Key<Set<String>>, item: String): Boolean {
        var added = false
        context.avpDataStore.edit { prefs ->
            val current = prefs[key] ?: emptySet()
            added = item !in current
            prefs[key] = if (added) current + item else current - item
        }
        return added
    }

    suspend fun setPasswordProtectEnabled(enabled: Boolean) {
        context.avpDataStore.edit {
            it[Keys.PASSWORD_ENABLED] = enabled
        }
    }

    suspend fun setAppPassword(password: String) {
        context.avpDataStore.edit {
            it[Keys.APP_PASSWORD] = password
        }
    }

    suspend fun addCustomIptvUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        context.avpDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_IPTV_URLS] = (prefs[Keys.CUSTOM_IPTV_URLS] ?: emptySet()) + clean
        }
    }

    suspend fun togglePinnedIptvCountry(country: String): Boolean = toggleInSet(Keys.PINNED_IPTV_COUNTRIES, country)
    suspend fun togglePinnedIptvChannel(streamUrl: String): Boolean = toggleInSet(Keys.PINNED_IPTV_CHANNELS, streamUrl)
    suspend fun toggleHiddenIptvChannel(streamUrl: String): Boolean = toggleInSet(Keys.HIDDEN_IPTV_CHANNELS, streamUrl)

    suspend fun recordChannelWatch(url: String, watchedMs: Long) {
        context.avpDataStore.edit { prefs ->
            prefs[Keys.CHANNEL_WATCH] = ChannelWatch.encode(
                ChannelWatch.record(ChannelWatch.decode(prefs[Keys.CHANNEL_WATCH]), url, watchedMs, System.currentTimeMillis()))
        }
    }

    suspend fun clearChannelWatch() {
        context.avpDataStore.edit { it.remove(Keys.CHANNEL_WATCH) }
    }

    suspend fun hideIptvChannels(streamUrls: Collection<String>) {
        if (streamUrls.isEmpty()) return
        context.avpDataStore.edit { prefs ->
            prefs[Keys.HIDDEN_IPTV_CHANNELS] = (prefs[Keys.HIDDEN_IPTV_CHANNELS] ?: emptySet()) + streamUrls
        }
    }

    suspend fun unhideAllIptvChannels() {
        context.avpDataStore.edit { it[Keys.HIDDEN_IPTV_CHANNELS] = emptySet() }
    }

    suspend fun importPortableSettings(s: AppSettings) {
        context.avpDataStore.edit {
            it[Keys.INTERFACE_SCALE] = s.interfaceScale
            it[Keys.HIGH_CONTRAST] = s.highContrast
            it[Keys.MODERN_LAYOUT] = s.modernLayout
            it[Keys.SMART_CHANNEL_SORT] = s.smartChannelSort
            it[Keys.CHANNEL_PREVIEW] = s.channelPreview
            it[Keys.START_ON_LAST_CHANNEL] = s.startOnLastChannel
            it[Keys.SKIP_INTERVAL] = s.skipIntervalSeconds
            it[Keys.RESUME_MODE] = s.resumeMode.name
            it[Keys.SKIP_INTRO] = s.skipIntro
            it[Keys.AUTO_PLAY_NEXT] = s.autoPlayNext
            it[Keys.VIEW_MODE] = s.defaultViewMode.name
            it[Keys.SORT_ORDER] = s.defaultSortOrder.name
            it[Keys.SHOW_ALPHABET_OVERLAY] = s.showAlphabetOverlay
            it[Keys.IPTV_CHANNEL_GRID_VIEW] = s.iptvChannelGridView
            it[Keys.NETWORK_CACHE_MS] = s.networkCacheMs
            it[Keys.IPTV_BUFFER_MS] = s.iptvBufferMs
            it[Keys.AUTO_LOWER_BITRATE] = s.autoLowerBitrate
            it[Keys.SHOW_BITSTREAM_SELECTOR] = s.showBitstreamSelector
        }
    }

    suspend fun saveFolderLayout(key: String, view: ViewMode, sort: SortOrder) {
        context.avpDataStore.edit { prefs ->
            val kept = prefs[Keys.FOLDER_LAYOUTS].orEmpty().filterNot { it.startsWith("$key|") }
                .sortedByDescending { it.substringAfterLast('|').toLongOrNull() ?: 0L }.take(255)
            prefs[Keys.FOLDER_LAYOUTS] = kept.toSet() + listOf(key, view.name, sort.name, System.currentTimeMillis()).joinToString("|")
        }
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
