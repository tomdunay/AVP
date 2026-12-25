package com.avp.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

@Immutable
internal data class BitstreamOption(
    val url: String,
    val bandwidthBps: Long,
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Float = 0f,
    /** The sound is a stream of its own, so the address of the picture alone would play silently. */
    val separateAudio: Boolean = false,
    /** Above 0: play the channel's normal address, limited to this height. */
    val maxHeight: Int = 0
) {
    val label: String
        get() {
            val res = when {
                height > 0 && frameRate >= 48f -> "${height}p${frameRate.roundToInt()}"
                height > 0 -> "${height}p"
                else -> ""
            }
            val rate = if (bandwidthBps > 0L) formatBitrate(bandwidthBps) else ""
            return when {
                res.isNotEmpty() && rate.isNotEmpty() -> "$res · $rate"
                res.isNotEmpty() -> res
                rate.isNotEmpty() -> rate
                else -> str(R.string.bitstream_auto)
            }
        }
}

internal fun formatBitrate(bps: Long): String {
    if (bps <= 0L) return ""
    return if (bps >= 1_000_000L) {
        String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
    } else {
        "${(bps / 1_000L).coerceAtLeast(1L)} kbps"
    }
}

internal fun formatBitrateMbps(mbps: Float): String {
    if (mbps <= 0.01f) return ""
    return if (mbps >= 1f) {
        String.format(Locale.US, "%.1f Mbps", mbps)
    } else {
        "${(mbps * 1000f).roundToInt().coerceAtLeast(1)} kbps"
    }
}

private val ATTR_REGEX = Regex("""([A-Z0-9-]+)=("([^"]*)"|([^,\s]+))""")
private val RES_REGEX = Regex("""^(\d+)x(\d+)$""", RegexOption.IGNORE_CASE)

/**
 * Extracts HLS variant bitstreams from an `#EXTM3U` master playlist, resolving relative URLs
 * against [masterUrl] and sorting highest-to-lowest bitrate.
 */
internal fun parseHlsVariants(masterUrl: String, playlistText: String): List<BitstreamOption> {
    val lines = playlistText.lineSequence().map { it.trim() }.toList()
    if (lines.none { it.startsWith("#EXTM3U") }) return emptyList()

    val baseUri = runCatching { URI(masterUrl) }.getOrNull()
    val seen = LinkedHashMap<String, BitstreamOption>()
    val audioGroups = HashSet<String>()
    fun attributes(raw: String) = ATTR_REGEX.findAll(raw).associate { match ->
        match.groupValues[1] to match.groupValues[3].ifEmpty { match.groupValues[4] }
    }
    for (line in lines) if (line.startsWith("#EXT-X-MEDIA:")) {
        val attrs = attributes(line.substringAfter(':'))
        if (attrs["TYPE"] == "AUDIO" && !attrs["URI"].isNullOrBlank()) attrs["GROUP-ID"]?.let(audioGroups::add)
    }
    var pendingAttrs: Map<String, String>? = null

    for (line in lines) {
        if (line.isEmpty()) continue
        if (line.startsWith("#EXT-X-STREAM-INF:")) {
            pendingAttrs = attributes(line.substringAfter(':'))
        } else if (line.startsWith("#")) {
            // Other tags (e.g. #EXT-X-I-FRAME-STREAM-INF) do not consume pending STREAM-INF.
            continue
        } else if (pendingAttrs != null) {
            val attrs = pendingAttrs
            pendingAttrs = null
            val resolved = runCatching {
                baseUri?.resolve(line)?.toString() ?: line
            }.getOrDefault(line)
            if (resolved.isBlank()) continue

            val bandwidth = attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
                ?: attrs["BANDWIDTH"]?.toLongOrNull()
                ?: 0L
            val resMatch = attrs["RESOLUTION"]?.let { RES_REGEX.matchEntire(it) }
            val width = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            val fps = attrs["FRAME-RATE"]?.toFloatOrNull() ?: 0f

            val option = BitstreamOption(
                url = resolved,
                bandwidthBps = bandwidth,
                width = width,
                height = height,
                frameRate = fps,
                separateAudio = attrs["AUDIO"] in audioGroups
            )
            val existing = seen[resolved]
            if (existing == null || option.bandwidthBps > existing.bandwidthBps) {
                seen[resolved] = option
            }
        }
    }

    return seen.values.sortedWith(
        compareByDescending<BitstreamOption> { it.bandwidthBps }
            .thenByDescending { it.height }
    )
}

/**
 * What to offer for the channel at [channelUrl]. Limiting the height keeps the channel's own address, with its sound
 * and without links that expire; only a second bitrate of the same height needs the address of that variant.
 */
internal fun qualityChoices(channelUrl: String, variants: List<BitstreamOption>): List<BitstreamOption> {
    val heights = HashSet<Int>()
    return variants.sortedWith(compareByDescending<BitstreamOption> { it.height }.thenByDescending { it.bandwidthBps })
        .mapNotNull { option ->
            when {
                option.height > 0 && heights.add(option.height) -> option.copy(url = channelUrl, maxHeight = option.height)
                option.separateAudio -> null
                else -> option
            }
        }.distinctBy { it.label }
}

/**
 * Fetches an HTTP(S) HLS master playlist (capped at 128 KB) and returns the qualities to offer.
 * Returns an empty list for non-HLS or single-rendition streams without throwing.
 */
internal suspend fun fetchHlsVariants(streamUrl: String): List<BitstreamOption> = withContext(Dispatchers.IO) {
    if (!streamUrl.startsWith("http://", ignoreCase = true) &&
        !streamUrl.startsWith("https://", ignoreCase = true)
    ) {
        return@withContext emptyList()
    }
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 4_000
            readTimeout = 4_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "AVP/1.1")
        }
        if (conn.responseCode !in 200..299) return@withContext emptyList()

        // Avoid reading raw video segments if the URL points directly to a TS/MP4 stream.
        val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
        if (contentType.startsWith("video/") && !contentType.contains("mpegurl")) {
            return@withContext emptyList()
        }

        val maxBytes = 128 * 1024
        val out = ByteArrayOutputStream()
        conn.inputStream.use { input ->
            val buf = ByteArray(4096)
            var total = 0
            while (total < maxBytes) {
                val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
                // Bail early if the first chunk is clearly binary / not an M3U playlist.
                if (total == read && !out.toString(Charsets.UTF_8.name()).trimStart().startsWith("#EXTM3U")) {
                    return@withContext emptyList()
                }
            }
        }
        val finalUrl = conn.url?.toString() ?: streamUrl
        qualityChoices(streamUrl, parseHlsVariants(finalUrl, out.toString(Charsets.UTF_8.name())))
    } catch (_: Exception) {
        emptyList()
    } finally {
        conn?.disconnect()
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HudBitrateBadge(
    label: String,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, HudHairline, shape)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.HighQuality,
            contentDescription = null,
            tint = AvpColors.TextSecondary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = AvpColors.TextSecondary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun BitstreamPickerDialog(
    variants: List<BitstreamOption>,
    selected: BitstreamOption?,
    liveBitrateMbps: Float,
    onSelect: (BitstreamOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val autoLabel = if (selected == null && liveBitrateMbps > 0.01f) {
        "${str(R.string.bitstream_auto)}  ·  ${formatBitrateMbps(liveBitrateMbps)}"
    } else {
        str(R.string.bitstream_auto)
    }
    AvpContextDialog(
        title = str(R.string.bitstream_title),
        scrollActions = true,
        onDismiss = onDismiss
    ) { firstFocus ->
        val autoSelected = selected == null
        AvpDialogActionRow(
            icon = if (autoSelected) Icons.Rounded.CheckCircle else Icons.Rounded.AutoAwesome,
            label = autoLabel,
            tint = if (autoSelected) AvpColors.PrimaryGlow else null,
            modifier = if (autoSelected) Modifier.focusRequester(firstFocus) else Modifier,
            onClick = {
                onSelect(null)
                onDismiss()
            }
        )
        variants.forEach { option ->
            val isSelected = selected == option
            AvpDialogActionRow(
                icon = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                label = option.label,
                tint = if (isSelected) AvpColors.PrimaryGlow else null,
                modifier = if (isSelected) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = {
                    onSelect(option)
                    onDismiss()
                }
            )
        }
    }
}
