package com.avp.tv.player

import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.db.WatchHistoryEntity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.channelStep
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Movies and episodes in an M3U playlist keep Left/Right for seeking. */
private val VIDEO_FILE = Regex("""\.(mp4|mkv|avi|mov|m4v|webm|wmv|flv)$""", RegexOption.IGNORE_CASE)

internal fun isVideoFileUrl(uri: String): Boolean =
    VIDEO_FILE.containsMatchIn(uri.substringBefore('?').substringBefore('#'))

/** Version 1.0.0 saved live channels with a running time, which made them look like half-watched videos. */
internal fun isMistimedChannel(entry: WatchHistoryEntity): Boolean = entry.durationMs > 0L && entry.serverId <= 0L &&
    FileFormatUtils.isStreamUri(entry.uri) && !isVideoFileUrl(entry.uri)

/** Live TV has no beginning or end to seek in, whatever length the stream reports. */
internal fun isLiveChannel(session: PlaybackSession): Boolean = !isVideoFileUrl(session.currentItem.fullUri) &&
    (session.isIptv || (session.server == null && FileFormatUtils.isStreamUri(session.currentItem.fullUri)))

internal fun canSurf(session: PlaybackSession): Boolean = session.isIptv && (session.playlist.size > 1 || session.channelListName != null || session.currentIndex < 0)

internal fun arrowsSurf(session: PlaybackSession): Boolean = canSurf(session) &&
    !isVideoFileUrl(session.currentItem.fullUri)

/** A number the user assigned wins; otherwise the number is the position in the list being watched. */
internal fun findChannel(number: Int, playlist: List<NetworkFileItem>, numbers: Map<String, Int>): Int? {
    val assigned = numbers.entries.firstOrNull { it.value == number }?.key
    val index = if (assigned == null) -1 else playlist.indexOfFirst { it.fullUri == assigned }
    return if (index >= 0) index else (number - 1).takeIf { it in playlist.indices }
}

/**
 * Changes live channels from the remote. The banner updates on every press, but the stream only
 * opens once the presses pause, so flipping through ten channels does not open ten streams.
 */
internal class ChannelSurf(private val scope: CoroutineScope) {
    sealed interface Banner {
        data class Channel(val index: Int) : Banner
        data class Typing(val digits: String, val match: Int?) : Banner
        data class Missing(val digits: String) : Banner
    }

    var playlist: List<NetworkFileItem> = emptyList()
    var current = 0
    var numbers: Map<String, Int> = emptyMap()
    var tune: (Int) -> Boolean = { false }

    var banner by mutableStateOf<Banner?>(null)
        private set
    private var pending: Int? = null
    private var tunedUri: String? = null
    private var job: Job? = null

    /** Moves by [delta], wrapping at either end of the list. */
    fun step(delta: Int) {
        if (playlist.isEmpty()) return
        val index = channelStep(pending ?: current, delta, playlist.size)
        pending = index
        banner = Banner.Channel(index)
        after(SETTLE_MS) { open(index) }
    }

    fun digit(value: Int) {
        val typed = (banner as? Banner.Typing)?.digits.orEmpty()
        val digits = if (typed.length < MAX_DIGITS) typed + value else value.toString()
        pending = null
        banner = Banner.Typing(digits, findChannel(digits.toInt(), playlist, numbers))
        after(TYPING_MS) { confirm() }
    }

    /** Opens the typed number now. False when no number is being typed. */
    fun confirm(): Boolean {
        val typed = banner as? Banner.Typing ?: return false
        if (typed.match != null) open(typed.match)
        else {
            banner = Banner.Missing(typed.digits)
            after(BANNER_MS) { banner = null }
        }
        return true
    }

    /** Back cancels a number or a channel change that has not opened yet. */
    fun cancel(): Boolean {
        val undecided = pending != null || banner is Banner.Typing
        if (undecided) clear()
        return undecided
    }

    fun clear() {
        job?.cancel()
        pending = null
        banner = null
    }

    /** True once for a channel opened from here: its banner already names it. */
    fun consumeTuned(uri: String): Boolean = (tunedUri == uri).also { tunedUri = null }

    private fun open(index: Int) {
        pending = null
        banner = Banner.Channel(index)
        if (index != current) {
            tunedUri = playlist.getOrNull(index)?.fullUri
            if (!tune(index)) tunedUri = null
        }
        after(BANNER_MS) { banner = null }
    }

    private fun after(ms: Long, action: () -> Unit) {
        val previous = job
        job = scope.launch {
            delay(ms)
            action()
        }
        previous?.cancel()
    }

    companion object {
        const val SETTLE_MS = 450L
        const val TYPING_MS = 1_800L
        const val BANNER_MS = 2_500L
        const val MAX_DIGITS = 4
        /** Holding the button moves about seven channels a second. */
        const val REPEAT_MS = 140L
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ChannelBanner(surf: ChannelSurf, modifier: Modifier = Modifier) {
    val banner = surf.banner ?: return
    val index = when (banner) {
        is ChannelSurf.Banner.Channel -> banner.index
        is ChannelSurf.Banner.Typing -> banner.match
        is ChannelSurf.Banner.Missing -> null
    }
    val item = index?.let { surf.playlist.getOrNull(it) }
    val number = when (banner) {
        is ChannelSurf.Banner.Channel -> (surf.numbers[item?.fullUri] ?: (banner.index + 1)).toString()
        is ChannelSurf.Banner.Typing -> banner.digits
        is ChannelSurf.Banner.Missing -> banner.digits
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(36.dp)
            .widthIn(max = 520.dp)
            .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(16.dp))
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        Text(number, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
            color = AvpColors.PrimaryGlow)
        if (item != null && index != null) {
            Spacer(Modifier.width(18.dp))
            Column {
                Text(item.name, style = MaterialTheme.typography.titleLarge, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(str(R.string.channel_x_of_y, index + 1, surf.playlist.size),
                    style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            }
        } else if (banner is ChannelSurf.Banner.Missing) {
            Spacer(Modifier.width(18.dp))
            Text(str(R.string.no_such_channel), style = MaterialTheme.typography.titleLarge, color = Color.White)
        }
    }
}
