package com.avp.tv.ui.settings

import com.avp.tv.i18n.str
import com.avp.tv.i18n.AppLanguage
import com.avp.tv.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.PrefWriter
import com.avp.tv.data.prefs.SettingsRepository.Keys
import com.avp.tv.data.share.ShareSupport
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.share.ShareAvpDialog
import com.avp.tv.ui.components.AvpDialogButton
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.AvpConfirmDialog
import com.avp.tv.ui.components.AvpTextField
import com.avp.tv.ui.theme.AvpColors

private val CACHE_OPTIONS = listOf(500, 1000, 1500, 2500, 4000, 6000)
private val IPTV_BUFFER_OPTIONS = listOf(2500, 4000, 6000, 10000, 15000)
private val SKIP_OPTIONS = listOf(5, 10, 15, 30, 60)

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
    val audioGranted = context.checkSelfPermission(audioPermission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val requestAudio = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> prefs.setPref(Keys.LEARN_INTROS, granted) }
    val canShareAvp = remember(context) { ShareSupport.isAvailable(context) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 44.dp)
    ) {
        item {
            Text(str(R.string.settings_title), style = MaterialTheme.typography.displaySmall, color = AvpColors.TextPrimary)
            Text(
                str(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            Spacer(Modifier.height(10.dp))
        }

        // --- Language (first, so it's easy to find even in a language you can't read) ---
        item { SectionHeader(str(R.string.section_language)) }
        item {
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

        item {
            SettingCycleRow(str(R.string.interface_scale), "", settings.interfaceScale.toString() + "%") {
                prefs.setPref(Keys.INTERFACE_SCALE, if (settings.interfaceScale >= 120) 90 else settings.interfaceScale + 10)
            }
        }
        item {
            SettingToggleRow(str(R.string.contrast_mode), "", settings.highContrast) {
                prefs.setPref(Keys.HIGH_CONTRAST, !settings.highContrast)
            }
        }

        item { SettingsTransfer(settings) }

        // --- Startup Screen ---
        item { SectionHeader(str(R.string.section_startup)) }

        item {
            SettingToggleRow(
                title = str(R.string.custom_start_screen),
                subtitle = str(R.string.custom_start_screen_sub),
                checked = settings.customStartScreenEnabled,
                onClick = { prefs.setPref(Keys.CUSTOM_START_SCREEN_ENABLED, !settings.customStartScreenEnabled) }
            )
        }

        if (settings.customStartScreenEnabled) {
            item {
                val activeStart = NavSection.entries.firstOrNull { it.name == settings.customStartScreen }
                    ?: NavSection.NETWORK
                SettingCycleRow(
                    title = str(R.string.start_screen),
                    subtitle = str(R.string.start_screen_sub),
                    value = activeStart.label,
                    accent = AvpColors.Secondary,
                    onClick = { prefs.setPref(Keys.CUSTOM_START_SCREEN, activeStart.nextEntry().name) }
                )
            }
        }

        // --- Playback Engine (LibVLC) ---
        item { SectionHeader(str(R.string.section_vlc_engine)) }

        item {
            SettingCycleRow(
                title = str(R.string.hw_acceleration),
                subtitle = str(R.string.hw_acceleration_sub),
                value = settings.hwDecodingMode.label,
                onClick = { prefs.setPref(Keys.HW_DECODING, settings.hwDecodingMode.nextEntry().name) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.lan_buffer),
                subtitle = str(R.string.lan_buffer_sub),
                value = str(R.string.value_ms, settings.networkCacheMs),
                onClick = { prefs.setPref(Keys.NETWORK_CACHE_MS, CACHE_OPTIONS.nextAfter(settings.networkCacheMs, 2)) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.iptv_buffer),
                subtitle = str(R.string.iptv_buffer_sub),
                value = str(R.string.value_ms, settings.iptvBufferMs),
                onClick = { prefs.setPref(Keys.IPTV_BUFFER_MS, IPTV_BUFFER_OPTIONS.nextAfter(settings.iptvBufferMs, 2)) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.auto_lower_bitrate),
                subtitle = str(R.string.auto_lower_bitrate_sub),
                checked = settings.autoLowerBitrate,
                onClick = { prefs.setPref(Keys.AUTO_LOWER_BITRATE, !settings.autoLowerBitrate) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.hdmi_passthrough),
                subtitle = str(R.string.hdmi_passthrough_sub),
                checked = settings.audioPassthrough,
                onClick = { prefs.setPref(Keys.AUDIO_PASSTHROUGH, !settings.audioPassthrough) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.skip_interval),
                subtitle = str(R.string.skip_interval_sub),
                value = str(R.string.value_seconds_short, settings.skipIntervalSeconds),
                onClick = { prefs.setPref(Keys.SKIP_INTERVAL, SKIP_OPTIONS.nextAfter(settings.skipIntervalSeconds, 1)) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.resume_behavior),
                subtitle = str(R.string.resume_behavior_sub),
                value = settings.resumeMode.label,
                onClick = { prefs.setPref(Keys.RESUME_MODE, settings.resumeMode.nextEntry().name) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.autoplay_next),
                subtitle = str(R.string.autoplay_next_sub),
                checked = settings.autoPlayNext,
                onClick = { prefs.setPref(Keys.AUTO_PLAY_NEXT, !settings.autoPlayNext) }
            )
        }

        item {
            SettingToggleRow(str(R.string.skip_intro), str(R.string.skip_intro_hint), settings.skipIntro) {
                prefs.setPref(Keys.SKIP_INTRO, !settings.skipIntro)
            }
        }
        if (settings.skipIntro) item {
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
        item { SectionHeader(str(R.string.section_video_enhancements)) }

        item {
            SettingCycleRow(
                title = str(R.string.sharpening),
                subtitle = str(R.string.sharpening_sub),
                value = settings.sharpeningLevel.label,
                accent = if (settings.sharpeningLevel != SharpeningLevel.OFF) AvpColors.Secondary else AvpColors.Primary,
                onClick = { prefs.setPref(Keys.SHARPENING, settings.sharpeningLevel.nextEntry().name) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.cinema_audio),
                subtitle = str(R.string.cinema_audio_sub),
                checked = settings.debandingEnabled,
                onClick = { prefs.setPref(Keys.DEBANDING, !settings.debandingEnabled) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.color_preset),
                subtitle = str(R.string.color_preset_sub),
                value = settings.colorPreset.label,
                accent = if (settings.colorPreset != ColorPreset.STANDARD) AvpColors.Secondary else AvpColors.Primary,
                onClick = { prefs.setPref(Keys.COLOR_PRESET, settings.colorPreset.nextEntry().name) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.deinterlace_mode),
                subtitle = str(R.string.deinterlace_mode_sub),
                value = settings.deinterlaceMode.label,
                onClick = { prefs.setPref(Keys.DEINTERLACE, settings.deinterlaceMode.nextEntry().name) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.auto_frame_rate),
                subtitle = str(R.string.auto_frame_rate_sub),
                checked = settings.autoFrameRateMatch,
                onClick = { prefs.setPref(Keys.AUTO_FPS, !settings.autoFrameRateMatch) }
            )
        }

        if (settings.activeEnhancementCount > 0) {
            item {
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
        item { SectionHeader(str(R.string.section_file_browser)) }

        item {
            SettingCycleRow(
                title = str(R.string.default_view_mode),
                subtitle = str(R.string.default_view_mode_sub),
                value = settings.defaultViewMode.label,
                onClick = { prefs.setPref(Keys.VIEW_MODE, settings.defaultViewMode.nextEntry().name) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.default_sort_order),
                subtitle = str(R.string.default_sort_order_sub),
                value = settings.defaultSortOrder.label,
                onClick = { prefs.setPref(Keys.SORT_ORDER, settings.defaultSortOrder.nextEntry().name) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.fast_scroll_overlay),
                subtitle = str(R.string.fast_scroll_overlay_sub),
                checked = settings.showAlphabetOverlay,
                onClick = { prefs.setPref(Keys.SHOW_ALPHABET_OVERLAY, !settings.showAlphabetOverlay) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.show_hidden_files),
                subtitle = str(R.string.show_hidden_files_sub),
                checked = settings.showHiddenFiles,
                onClick = { prefs.setPref(Keys.SHOW_HIDDEN, !settings.showHiddenFiles) }
            )
        }

        // --- Share AVP (phones and tablets only) ---
        if (canShareAvp) {
            item { SectionHeader(str(R.string.section_share)) }

            item {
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
        item { SectionHeader(str(R.string.section_security)) }

        item {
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

        item {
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
        item { SectionHeader(str(R.string.section_storage)) }

        item {
            SettingCycleRow(
                title = str(R.string.clear_dir_cache),
                subtitle = str(R.string.clear_dir_cache_sub),
                value = str(R.string.action_clear),
                accent = AvpColors.Primary,
                onClick = onClearCache
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.clear_watch_history),
                subtitle = str(R.string.clear_watch_history_sub),
                value = str(R.string.action_clear),
                accent = AvpColors.Danger,
                onClick = { showClearHistoryConfirm = true }
            )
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

@Composable
private fun SetPasswordDialog(
    hasExistingPassword: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onRemove: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AvpDialogContainer(width = 440.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Text(
            text = str(if (hasExistingPassword) R.string.change_app_password else R.string.set_app_password),
            style = MaterialTheme.typography.headlineMedium,
            color = AvpColors.TextPrimary
        )
        Text(
            text = str(if (hasExistingPassword) R.string.password_keep_hint else R.string.set_app_password_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = AvpColors.TextSecondary
        )
        AvpTextField(password, { password = it; error = null }, str(R.string.password), password = true)
        if (password.isNotBlank()) {
            AvpTextField(confirmation, { confirmation = it; error = null }, str(R.string.password_confirm), password = true)
        }
        Text(
            text = str(R.string.password_forgot_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = AvpColors.TextMuted
        )
        error?.let {
            Text(text = it, style = MaterialTheme.typography.bodyMedium, color = AvpColors.Danger)
        }
        if (hasExistingPassword) {
            AvpDialogButton(
                label = str(R.string.password_remove),
                danger = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = onRemove
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpDialogButton(label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpDialogButton(label = str(R.string.action_save), primary = true, onClick = {
                when {
                    password.isBlank() && hasExistingPassword -> onDismiss()
                    password.isBlank() -> onRemove()
                    password.length < 4 -> error = str(R.string.password_too_short)
                    password != confirmation -> error = str(R.string.password_mismatch)
                    else -> onSave(password)
                }
            })
        }
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LanguageDialog(
    currentTag: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val initialFocus = remember { FocusRequester() }
    AvpDialogContainer(
        width = 440.dp,
        verticalSpacing = 8.dp,
        modifier = Modifier.verticalScroll(rememberScrollState()),
        onDismiss = onDismiss
    ) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(50)
            runCatching { initialFocus.requestFocus() }
        }
        Text(text = str(R.string.language), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
        Spacer(Modifier.height(4.dp))
        AppLanguage.options.forEach { option ->
            val selected = option.tag == currentTag
            val label = option.nativeName.ifBlank { str(R.string.language_system_default) }
            Surface(
                onClick = { onSelect(option.tag) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (selected) Modifier.focusRequester(initialFocus) else Modifier),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (selected) AvpColors.Surface else Color.Transparent,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (selected) Text("✓", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = AvpColors.TextMuted,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingCycleRow(
    title: String,
    subtitle: String,
    value: String,
    accent: Color = AvpColors.Secondary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.012f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface,
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    SettingCycleRow(
        title = title,
        subtitle = subtitle,
        value = if (checked) str(R.string.value_on) else str(R.string.value_off),
        accent = if (checked) AvpColors.Secondary else AvpColors.TextMuted,
        onClick = onClick
    )
}
