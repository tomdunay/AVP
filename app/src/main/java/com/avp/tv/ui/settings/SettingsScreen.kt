package com.avp.tv.ui.settings

import com.avp.tv.ui.modern.isTv
import com.avp.tv.ui.modern.TopTab
import com.avp.tv.ui.settings.SettingsGroup.CLASSIC
import com.avp.tv.ui.settings.SettingsGroup.ADVANCED
import com.avp.tv.ui.settings.SettingsGroup.LIBRARY
import com.avp.tv.ui.settings.SettingsGroup.LIVE
import com.avp.tv.ui.settings.SettingsGroup.PLAYBACK
import com.avp.tv.ui.settings.SettingsGroup.APPEARANCE
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.annotation.StringRes
import com.avp.tv.ui.modern.ChipBar
import com.avp.tv.ui.modern.Chip
import com.avp.tv.ui.theme.LocalModernUi
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.PrefWriter
import com.avp.tv.data.prefs.SettingsRepository.Keys
import com.avp.tv.data.share.ShareSupport
import com.avp.tv.i18n.AppLanguage
import com.avp.tv.i18n.str
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.components.AvpConfirmDialog
import com.avp.tv.ui.share.ShareAvpDialog
import com.avp.tv.ui.theme.AvpColors

private val CACHE_OPTIONS = listOf(500, 1000, 1500, 2500, 4000, 6000)
private val IPTV_BUFFER_OPTIONS = listOf(2500, 4000, 6000, 10000, 15000)
private val SKIP_OPTIONS = listOf(5, 10, 15, 30, 60)

/** The pages of Settings in the new layout. The classic layout shows everything on one page. */
private enum class SettingsGroup(@param:StringRes val labelRes: Int) {
    APPEARANCE(R.string.settings_appearance),
    PLAYBACK(R.string.settings_playback),
    LIVE(R.string.nav_live_tv),
    LIBRARY(R.string.nav_library),
    ADVANCED(R.string.settings_advanced),

    /** Only of use with the menu on the left. */
    CLASSIC(R.string.layout_classic)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    prefs: PrefWriter,
    onSetPasswordProtectEnabled: (Boolean) -> Unit,
    onSetAppPassword: (String) -> Unit,
    onResetEnhancements: () -> Unit,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit
) {
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val audioPermission = android.Manifest.permission.RECORD_AUDIO
    val audioGranted = context.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED
    val requestAudio = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> prefs.setPref(Keys.LEARN_INTROS, granted) }
    val canShareAvp = remember(context) { ShareSupport.isAvailable(context) }

    val modern = LocalModernUi.current
    val tvContext = LocalContext.current
    val onTv = remember { tvContext.isTv }
    var category by rememberSaveable { mutableStateOf(APPEARANCE) }
    fun LazyListScope.entry(group: SettingsGroup, content: @Composable LazyItemScope.() -> Unit) {
        if (if (modern) group == category else true) item(content = content)
    }

    Column(Modifier.fillMaxSize()) {
    if (modern) ChipBar(
        SettingsGroup.entries.filter { it != CLASSIC }.map { group -> Chip(group.name, str(group.labelRes)) { category = group } },
        category.name, Modifier.padding(top = 4.dp)
    )
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 32.dp, vertical = if (modern) 8.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 44.dp)
    ) {
        if (!modern) item {
            Text(str(R.string.settings_title), style = MaterialTheme.typography.displaySmall, color = AvpColors.TextPrimary)
            Text(
                str(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            Spacer(Modifier.height(10.dp))
        }

        entry(APPEARANCE) {
            SettingCycleRow(
                title = str(R.string.layout),
                subtitle = str(R.string.layout_sub),
                value = str(if (settings.modernLayout) R.string.layout_new else R.string.layout_classic),
                onClick = { prefs.setPref(Keys.MODERN_LAYOUT, !settings.modernLayout) }
            )
        }

        // --- Language (first, so it's easy to find even in a language you can't read) ---
        entry(CLASSIC) { SectionHeader(str(R.string.section_language)) }
        entry(APPEARANCE) {
            val currentTag = remember(context) { AppLanguage.currentTag(context) }
            val current = AppLanguage.options.firstOrNull { it.tag == currentTag }
            val title = str(R.string.language)
            SettingCycleRow(
                // Always include the English word so the row can be found after picking the wrong language
                title = if (title == "Language") title else "$title (Language)",
                subtitle = str(R.string.language_sub),
                value = current?.nativeName?.ifBlank { null } ?: str(R.string.language_system_default),
                accent = AvpColors.Secondary,
                onClick = { showLanguageDialog = true }
            )
        }

        entry(APPEARANCE) {
            SettingCycleRow(str(R.string.interface_scale), "", settings.interfaceScale.toString() + "%") {
                prefs.setPref(Keys.INTERFACE_SCALE, if (settings.interfaceScale >= 120) 90 else settings.interfaceScale + 10)
            }
        }
        entry(APPEARANCE) {
            SettingToggleRow(str(R.string.contrast_mode), "", settings.highContrast) {
                prefs.setPref(Keys.HIGH_CONTRAST, !settings.highContrast)
            }
        }

        entry(ADVANCED) { SettingsTransfer(settings) }

        if (modern) {
            entry(APPEARANCE) { SectionHeader(str(R.string.top_menu)) }
            TopTab.entries.filter { it.canHide }.forEach { tab ->
                entry(APPEARANCE) {
                    val hidden = settings.hiddenSections
                    val shown = tab.isShown(hidden)
                    SettingToggleRow(str(tab.labelRes), if (tab == TopTab.LIVE || tab == TopTab.LIBRARY) str(R.string.top_menu_sub) else "", shown) {
                        prefs.setPref(Keys.HIDDEN_SECTIONS, if (shown) hidden + tab.hiddenKey else hidden - tab.hiddenKey)
                    }
                }
            }
        }

        entry(CLASSIC) { SectionHeader(str(R.string.sidebar_buttons)) }
        if (!modern) NavSection.entries.filterNot { it == NavSection.SETTINGS }.forEach { section ->
            item(key = "sidebar_${section.name}") {
                val hidden = settings.hiddenSections
                val visible = section.visibleInRail(hidden)
                SettingToggleRow(section.label, "", visible) {
                    prefs.setPref(Keys.HIDDEN_SECTIONS, if (visible) hidden + section.name else hidden - section.name)
                }
            }
        }

        // --- Startup Screen ---
        entry(CLASSIC) { SectionHeader(str(R.string.section_startup)) }

        entry(CLASSIC) {
            SettingToggleRow(
                title = str(R.string.custom_start_screen),
                subtitle = str(R.string.custom_start_screen_sub),
                checked = settings.customStartScreenEnabled,
                onClick = { prefs.setPref(Keys.CUSTOM_START_SCREEN_ENABLED, !settings.customStartScreenEnabled) }
            )
        }

        if (settings.customStartScreenEnabled) {
            entry(CLASSIC) {
                val choices = NavSection.entries.filter { it.visibleInRail(settings.hiddenSections) }
                val activeStart = choices.firstOrNull { it.name == settings.customStartScreen } ?: choices.first()
                SettingCycleRow(
                    title = str(R.string.start_screen),
                    subtitle = str(R.string.start_screen_sub),
                    value = activeStart.label,
                    accent = AvpColors.Secondary,
                    onClick = { prefs.setPref(Keys.CUSTOM_START_SCREEN, choices.nextAfter(activeStart).name) }
                )
            }
        }

        // --- Playback Engine (LibVLC) ---
        entry(CLASSIC) { SectionHeader(str(R.string.section_vlc_engine)) }

        entry(ADVANCED) {
            SettingCycleRow(
                title = str(R.string.hw_acceleration),
                subtitle = str(R.string.hw_acceleration_sub),
                value = settings.hwDecodingMode.label,
                onClick = { prefs.setPref(Keys.HW_DECODING, settings.hwDecodingMode.nextEntry().name) }
            )
        }

        entry(ADVANCED) {
            SettingCycleRow(
                title = str(R.string.lan_buffer),
                subtitle = str(R.string.lan_buffer_sub),
                value = str(R.string.value_ms, settings.networkCacheMs),
                onClick = { prefs.setPref(Keys.NETWORK_CACHE_MS, CACHE_OPTIONS.nextAfter(settings.networkCacheMs, 2)) }
            )
        }

        entry(ADVANCED) {
            SettingCycleRow(
                title = str(R.string.iptv_buffer),
                subtitle = str(R.string.iptv_buffer_sub),
                value = str(R.string.value_ms, settings.iptvBufferMs),
                onClick = { prefs.setPref(Keys.IPTV_BUFFER_MS, IPTV_BUFFER_OPTIONS.nextAfter(settings.iptvBufferMs, 2)) }
            )
        }

        entry(LIVE) {
            SettingToggleRow(
                title = str(R.string.smart_channel_sort),
                subtitle = str(R.string.smart_channel_sort_sub),
                checked = settings.smartChannelSort,
                onClick = { prefs.setPref(Keys.SMART_CHANNEL_SORT, !settings.smartChannelSort) }
            )
        }

        entry(LIVE) {
            SettingToggleRow(str(R.string.start_last_channel), str(R.string.start_last_channel_sub), settings.startOnLastChannel) {
                prefs.setPref(Keys.START_ON_LAST_CHANNEL, !settings.startOnLastChannel)
            }
        }

        if (modern && onTv) entry(LIVE) {
            SettingToggleRow(str(R.string.channel_preview), str(R.string.channel_preview_sub), settings.channelPreview) {
                prefs.setPref(Keys.CHANNEL_PREVIEW, !settings.channelPreview)
            }
        }

        entry(LIVE) {
            SettingToggleRow(
                title = str(R.string.auto_lower_bitrate),
                subtitle = str(R.string.auto_lower_bitrate_sub),
                checked = settings.autoLowerBitrate,
                onClick = { prefs.setPref(Keys.AUTO_LOWER_BITRATE, !settings.autoLowerBitrate) }
            )
        }

        // The new layout always has this choice under More.
        if (!modern) entry(LIVE) {
            SettingToggleRow(
                title = str(R.string.show_bitstream_selector),
                subtitle = str(R.string.show_bitstream_selector_sub),
                checked = settings.showBitstreamSelector,
                onClick = { prefs.setPref(Keys.SHOW_BITSTREAM_SELECTOR, !settings.showBitstreamSelector) }
            )
        }

        entry(PLAYBACK) {
            SettingToggleRow(
                title = str(R.string.hdmi_passthrough),
                subtitle = str(R.string.hdmi_passthrough_sub),
                checked = settings.audioPassthrough,
                onClick = { prefs.setPref(Keys.AUDIO_PASSTHROUGH, !settings.audioPassthrough) }
            )
        }

        entry(PLAYBACK) {
            SettingCycleRow(
                title = str(R.string.skip_interval),
                subtitle = str(R.string.skip_interval_sub),
                value = str(R.string.value_seconds_short, settings.skipIntervalSeconds),
                onClick = { prefs.setPref(Keys.SKIP_INTERVAL, SKIP_OPTIONS.nextAfter(settings.skipIntervalSeconds, 1)) }
            )
        }

        entry(PLAYBACK) {
            SettingCycleRow(
                title = str(R.string.resume_behavior),
                subtitle = str(R.string.resume_behavior_sub),
                value = settings.resumeMode.label,
                onClick = { prefs.setPref(Keys.RESUME_MODE, settings.resumeMode.nextEntry().name) }
            )
        }

        entry(PLAYBACK) {
            SettingToggleRow(
                title = str(R.string.autoplay_next),
                subtitle = str(R.string.autoplay_next_sub),
                checked = settings.autoPlayNext,
                onClick = { prefs.setPref(Keys.AUTO_PLAY_NEXT, !settings.autoPlayNext) }
            )
        }

        entry(PLAYBACK) {
            SettingToggleRow(str(R.string.skip_intro), str(R.string.skip_intro_hint), settings.skipIntro) {
                prefs.setPref(Keys.SKIP_INTRO, !settings.skipIntro)
            }
        }
        if (settings.skipIntro) entry(PLAYBACK) {
            SettingToggleRow(str(R.string.learn_intros),
                str(if (settings.audioPassthrough) R.string.intro_passthrough else R.string.learn_intros_hint),
                settings.learnIntros && audioGranted && !settings.audioPassthrough) {
                when {
                    settings.audioPassthrough -> Unit
                    audioGranted -> prefs.setPref(Keys.LEARN_INTROS, !settings.learnIntros)
                    else -> requestAudio.launch(audioPermission)
                }
            }
        }

        // --- Video Enhancements ---
        entry(PLAYBACK) { SectionHeader(str(R.string.section_video_enhancements)) }

        entry(PLAYBACK) {
            SettingCycleRow(
                title = str(R.string.sharpening),
                subtitle = str(R.string.sharpening_sub),
                value = settings.sharpeningLevel.label,
                accent = if (settings.sharpeningLevel != SharpeningLevel.OFF) AvpColors.Secondary else AvpColors.Primary,
                onClick = { prefs.setPref(Keys.SHARPENING, settings.sharpeningLevel.nextEntry().name) }
            )
        }

        entry(PLAYBACK) {
            SettingToggleRow(
                title = str(R.string.cinema_audio),
                subtitle = str(R.string.cinema_audio_sub),
                checked = settings.debandingEnabled,
                onClick = { prefs.setPref(Keys.DEBANDING, !settings.debandingEnabled) }
            )
        }

        entry(PLAYBACK) {
            SettingCycleRow(
                title = str(R.string.color_preset),
                subtitle = str(R.string.color_preset_sub),
                value = settings.colorPreset.label,
                accent = if (settings.colorPreset != ColorPreset.STANDARD) AvpColors.Secondary else AvpColors.Primary,
                onClick = { prefs.setPref(Keys.COLOR_PRESET, settings.colorPreset.nextEntry().name) }
            )
        }

        entry(PLAYBACK) {
            SettingCycleRow(
                title = str(R.string.deinterlace_mode),
                subtitle = str(R.string.deinterlace_mode_sub),
                value = settings.deinterlaceMode.label,
                onClick = { prefs.setPref(Keys.DEINTERLACE, settings.deinterlaceMode.nextEntry().name) }
            )
        }

        entry(PLAYBACK) {
            SettingToggleRow(
                title = str(R.string.auto_frame_rate),
                subtitle = str(R.string.auto_frame_rate_sub),
                checked = settings.autoFrameRateMatch,
                onClick = { prefs.setPref(Keys.AUTO_FPS, !settings.autoFrameRateMatch) }
            )
        }

        if (settings.activeEnhancementCount > 0) {
            entry(PLAYBACK) {
                SettingCycleRow(
                    title = str(R.string.reset_video_enhancements),
                    subtitle = str(R.string.reset_video_enhancements_sub),
                    value = str(R.string.action_reset),
                    accent = AvpColors.Danger,
                    onClick = onResetEnhancements
                )
            }
        }

        // --- Navigation & UI ---
        entry(CLASSIC) { SectionHeader(str(R.string.section_file_browser)) }

        entry(LIBRARY) {
            SettingCycleRow(
                title = str(R.string.default_view_mode),
                subtitle = str(R.string.default_view_mode_sub),
                value = settings.defaultViewMode.label,
                onClick = { prefs.setPref(Keys.VIEW_MODE, settings.defaultViewMode.nextEntry().name) }
            )
        }

        entry(LIBRARY) {
            SettingCycleRow(
                title = str(R.string.default_sort_order),
                subtitle = str(R.string.default_sort_order_sub),
                value = settings.defaultSortOrder.label,
                onClick = { prefs.setPref(Keys.SORT_ORDER, settings.defaultSortOrder.nextEntry().name) }
            )
        }

        entry(LIBRARY) {
            SettingToggleRow(
                title = str(R.string.fast_scroll_overlay),
                subtitle = str(R.string.fast_scroll_overlay_sub),
                checked = settings.showAlphabetOverlay,
                onClick = { prefs.setPref(Keys.SHOW_ALPHABET_OVERLAY, !settings.showAlphabetOverlay) }
            )
        }

        entry(LIBRARY) {
            SettingToggleRow(
                title = str(R.string.show_hidden_files),
                subtitle = str(R.string.show_hidden_files_sub),
                checked = settings.showHiddenFiles,
                onClick = { prefs.setPref(Keys.SHOW_HIDDEN, !settings.showHiddenFiles) }
            )
        }

        // --- Share AVP (phones and tablets only) ---
        if (canShareAvp) {
            entry(ADVANCED) { SectionHeader(str(R.string.section_share)) }

            entry(ADVANCED) {
                SettingCycleRow(
                    title = str(R.string.share_avp),
                    subtitle = str(R.string.share_avp_sub),
                    value = str(R.string.action_open),
                    accent = AvpColors.Primary,
                    onClick = { showShareDialog = true }
                )
            }
        }

        // --- Security ---
        entry(ADVANCED) { SectionHeader(str(R.string.section_security)) }

        entry(ADVANCED) {
            SettingToggleRow(
                title = str(R.string.password_protect),
                subtitle = str(R.string.password_protect_sub),
                checked = settings.passwordProtectEnabled,
                onClick = {
                    if (!settings.passwordProtectEnabled && settings.appPassword.isBlank()) {
                        showPasswordDialog = true
                    } else {
                        onSetPasswordProtectEnabled(!settings.passwordProtectEnabled)
                    }
                }
            )
        }

        entry(ADVANCED) {
            SettingCycleRow(
                title = str(R.string.app_password),
                subtitle = str(R.string.app_password_sub),
                value = if (settings.appPassword.isNotBlank()) str(R.string.password_set_edit) else str(R.string.not_set),
                accent = if (settings.appPassword.isNotBlank()) AvpColors.Secondary else AvpColors.TextMuted,
                onClick = {
                    showPasswordDialog = true
                }
            )
        }

        // --- Maintenance ---
        entry(ADVANCED) { SectionHeader(str(R.string.section_storage)) }

        entry(ADVANCED) {
            SettingCycleRow(
                title = str(R.string.clear_dir_cache),
                subtitle = str(R.string.clear_dir_cache_sub),
                value = str(R.string.action_clear),
                accent = AvpColors.Primary,
                onClick = onClearCache
            )
        }

        entry(LIBRARY) {
            SettingCycleRow(
                title = str(R.string.clear_watch_history),
                subtitle = str(R.string.clear_watch_history_sub),
                value = str(R.string.action_clear),
                accent = AvpColors.Danger,
                onClick = { showClearHistoryConfirm = true }
            )
        }
    }
    }

    if (showPasswordDialog) {
        SetPasswordDialog(
            hasExistingPassword = settings.appPassword.isNotBlank(),
            onDismiss = { showPasswordDialog = false },
            onSave = { newPassword ->
                onSetAppPassword(newPassword)
                showPasswordDialog = false
            },
            onRemove = {
                onSetAppPassword("")
                showPasswordDialog = false
            }
        )
    }

    if (showClearHistoryConfirm) {
        AvpConfirmDialog(
            title = str(R.string.clear_history_confirm_title),
            message = str(R.string.clear_history_confirm_message),
            confirmLabel = str(R.string.clear_watch_history),
            onDismiss = { showClearHistoryConfirm = false },
            onConfirm = {
                showClearHistoryConfirm = false
                onClearHistory()
            }
        )
    }

    if (showShareDialog) {
        ShareAvpDialog(onDismiss = { showShareDialog = false })
    }

    if (showLanguageDialog) {
        LanguageDialog(
            currentTag = AppLanguage.currentTag(context),
            onDismiss = { showLanguageDialog = false },
            onSelect = { tag ->
                showLanguageDialog = false
                context.findActivity()?.let { AppLanguage.set(it, tag) }
            }
        )
    }

}

private inline fun <reified T : Enum<T>> T.nextEntry(): T {
    val all = enumValues<T>()
    return all[(ordinal + 1) % all.size]
}

private fun <T> List<T>.nextAfter(current: T, fallbackIndex: Int = 0): T {
    val idx = indexOf(current).let { if (it < 0) fallbackIndex else it }
    return this[(idx + 1) % size]
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
