package com.avp.tv.ui.modern

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.theme.AvpColors

internal enum class HelpTopic(@param:StringRes val labelRes: Int) {
    START(R.string.help_start),
    WATCHING(R.string.help_watching),
    CHANNELS(R.string.help_channels),
    VIDEOS(R.string.help_videos),
    SEARCH(R.string.nav_search),
    SETTINGS(R.string.nav_settings),
    PROBLEMS(R.string.help_problems);

    fun isShown(hidden: Set<String>) = when (this) {
        WATCHING, CHANNELS -> TopTab.LIVE.isShown(hidden)
        VIDEOS -> TopTab.LIBRARY.isShown(hidden)
        SEARCH -> TopTab.SEARCH.isShown(hidden)
        else -> true
    }
}

/** One thing to do and how to do it. [names] are the app's own labels, so the text always says what is on the screen. */
internal class HelpLine(
    @param:StringRes val title: Int, @param:StringRes val text: Int, @param:StringRes vararg val names: Int
)

/**
 * What the Help page says. Keep it in step with the app: whoever changes what a button does or where something is
 * changes the line here, in every language, using words that need no technical knowledge.
 */
internal fun helpLines(topic: HelpTopic, onTv: Boolean, hidden: Set<String>): List<HelpLine> {
    val live = TopTab.LIVE.isShown(hidden)
    val library = TopTab.LIBRARY.isShown(hidden)
    return when (topic) {
        HelpTopic.START -> listOfNotNull(
            HelpLine(R.string.help_move_t, R.string.help_move).takeIf { onTv },
            HelpLine(R.string.help_open_t, if (onTv) R.string.help_open else R.string.help_open_touch),
            HelpLine(R.string.help_more_t, if (onTv) R.string.help_more else R.string.help_more_touch),
            HelpLine(R.string.help_back_t, R.string.help_back),
            HelpLine(R.string.help_pages_t, if (onTv) R.string.help_pages else R.string.help_pages_touch)
        )
        HelpTopic.WATCHING -> if (onTv) listOf(
            HelpLine(R.string.help_change_t, R.string.help_change),
            HelpLine(R.string.help_guide_t, R.string.help_guide),
            HelpLine(R.string.help_pause_t, R.string.help_pause),
            HelpLine(R.string.help_buttons_t, R.string.help_buttons),
            HelpLine(R.string.help_keep_t, R.string.help_keep, R.string.cd_favorite, R.string.my_channels),
            HelpLine(R.string.help_last_t, R.string.help_last, R.string.last_channel),
            HelpLine(R.string.help_small_t, R.string.help_small),
            HelpLine(R.string.help_sleep_t, R.string.help_sleep, R.string.more, R.string.playback_info, R.string.sleep_timer)
        ) else listOf(
            HelpLine(R.string.help_buttons_t, R.string.help_buttons_touch),
            HelpLine(R.string.help_guide_t, R.string.help_guide_touch, R.string.channel_guide),
            HelpLine(R.string.help_keep_t, R.string.help_keep_touch, R.string.cd_favorite, R.string.my_channels),
            HelpLine(R.string.help_small_t, R.string.help_small_touch),
            HelpLine(R.string.help_volume_t, R.string.help_volume_touch),
            HelpLine(R.string.help_sleep_t, R.string.help_sleep_touch, R.string.more, R.string.playback_info, R.string.sleep_timer)
        )
        HelpTopic.CHANNELS -> listOfNotNull(
            HelpLine(R.string.help_find_channel_t, R.string.help_find_channel, R.string.nav_live_tv, R.string.iptv_source_countries),
            HelpLine(R.string.help_preview_t, R.string.help_preview).takeIf { onTv },
            HelpLine(R.string.help_keep_t, if (onTv) R.string.help_star else R.string.help_star_touch, R.string.my_channels),
            HelpLine(R.string.help_recent_t, R.string.help_recent, R.string.nav_live_tv, R.string.recent_channels),
            HelpLine(R.string.help_check_t, R.string.help_check, R.string.find_working_channels)
        )
        HelpTopic.VIDEOS -> listOf(
            HelpLine(R.string.help_resume_t, R.string.help_resume, R.string.nav_home, R.string.continue_watching),
            HelpLine(R.string.help_find_video_t, R.string.help_find_video, R.string.nav_library),
            HelpLine(R.string.help_add_server_t, R.string.help_add_server, R.string.nav_library, R.string.add_server, R.string.guest_access),
            HelpLine(R.string.help_skip_t, if (onTv) R.string.help_skip else R.string.help_skip_touch),
            HelpLine(R.string.help_subtitles_t, if (onTv) R.string.help_subtitles else R.string.help_subtitles_touch, R.string.subtitles),
            HelpLine(R.string.help_keep_video_t, if (onTv) R.string.help_keep_video else R.string.help_keep_video_touch, R.string.nav_home)
        )
        HelpTopic.SEARCH -> listOfNotNull(
            HelpLine(R.string.help_search_t, if (onTv) R.string.help_search else R.string.help_search_touch, R.string.nav_search),
            HelpLine(R.string.help_results_t, if (onTv) R.string.help_results else R.string.help_results_touch),
            HelpLine(R.string.help_wait_t, R.string.help_wait).takeIf { live }
        )
        HelpTopic.SETTINGS -> listOfNotNull(
            HelpLine(R.string.help_size_t, R.string.help_go_and_change, R.string.nav_settings, R.string.settings_appearance, R.string.interface_scale),
            HelpLine(R.string.help_language_t, R.string.help_go_and_change, R.string.nav_settings, R.string.settings_appearance, R.string.language),
            HelpLine(R.string.help_start_last_t, R.string.help_go_and_change, R.string.nav_settings, R.string.nav_live_tv, R.string.start_last_channel)
                .takeIf { live },
            HelpLine(R.string.help_no_preview_t, R.string.help_go_and_change, R.string.nav_settings, R.string.nav_live_tv, R.string.channel_preview)
                .takeIf { live && onTv },
            HelpLine(R.string.help_hide_page_t, R.string.help_hide_page, R.string.nav_settings, R.string.settings_appearance, R.string.top_menu)
        )
        HelpTopic.PROBLEMS -> listOfNotNull(
            HelpLine(R.string.help_dead_t, R.string.help_dead, R.string.next_channel).takeIf { live },
            HelpLine(R.string.help_stops_t, R.string.help_stops),
            HelpLine(R.string.help_no_videos_t, R.string.help_no_videos).takeIf { library },
            HelpLine(R.string.help_stuck_t, R.string.help_stuck)
        )
    }
}

/** How to use AVP, in plain words, for the device it runs on. */
@Composable
internal fun HelpPage(hidden: Set<String>) {
    val context = LocalContext.current
    val onTv = remember { context.isTv }
    var topic by rememberSaveable { mutableStateOf(HelpTopic.START) }
    Column(Modifier.fillMaxSize()) {
        ChipBar(
            HelpTopic.entries.filter { it.isShown(hidden) }.map { Chip(it.name, str(it.labelRes)) { topic = it } },
            topic.name, Modifier.padding(top = 4.dp)
        )
        key(topic) {
            LazyColumn(
                Modifier.fillMaxSize(), rememberLazyListState(),
                PaddingValues(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(helpLines(topic, onTv, hidden), key = { it.title }) { HelpCard(it) }
            }
        }
    }
}

/** Can be highlighted, though there is nothing to press: that is how a remote scrolls the page. */
@Composable
private fun HelpCard(line: HelpLine) {
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    val names = line.names.map { str(it) }.toTypedArray()
    Column(
        Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .background(if (focused) AvpColors.SurfaceFocused else AvpColors.Surface, shape)
            .border(2.dp, if (focused) AvpColors.Primary else Color.Transparent, shape)
            .focusable().padding(horizontal = 18.dp, vertical = 14.dp),
        Arrangement.spacedBy(4.dp)
    ) {
        Text(str(line.title), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
        Text(str(line.text, *names), style = MaterialTheme.typography.titleMedium, color = if (focused) Color.White else AvpColors.TextSecondary)
    }
}
