package com.avp.tv.ui.iptv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.ui.components.*
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

@Composable
internal fun GroupPicker(labels: Map<String, ChannelLabel>, close: () -> Unit, select: (String) -> Unit) {
    val groups = labels.values.map { it.group }.filter { it.isNotEmpty() }.distinct().sorted()
    AvpContextDialog("My groups", scrollActions = true, onDismiss = close) { focus ->
        if (groups.isEmpty()) {
            Text("Hold OK on a channel to assign a group and a channel number. Search #12 to find channel 12.", color = AvpColors.TextPrimary)
            AvpDialogButton(label = str(R.string.action_cancel), modifier = Modifier.focusRequester(focus), onClick = close)
        }
        groups.forEachIndexed { i, group ->
            AvpDialogActionRow(Icons.Rounded.LiveTv, group,
                modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier) { select("group:$group") }
        }
    }
}

@Composable
internal fun ChannelEditor(directory: ChannelDirectory, channel: IptvChannel, label: ChannelLabel?, close: () -> Unit) {
    var group by remember { mutableStateOf(label?.group.orEmpty()) }
    var number by remember { mutableStateOf(label?.number?.toString().orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    val checks by produceState(emptyList<Long>(), channel.streamUrl) {
        value = withContext(Dispatchers.IO) { directory.checks(channel.streamUrl) }
    }
    AvpDialogContainer(width = 500.dp, onDismiss = close) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(channel.name, color = AvpColors.TextPrimary)
            AvpTextField(group, { group = it.take(40) }, "Group name")
            AvpTextField(number, { number = it.take(4); invalid = false }, "Channel number · 1–9999")
            Text(if (invalid) "Choose an unused number from 1 to 9999." else "Leave blank to remove. Search #12 to find channel 12.",
                color = if (invalid) AvpColors.Danger else AvpColors.TextSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                AvpDialogButton(label = str(R.string.action_cancel), onClick = close)
                Spacer(Modifier.width(10.dp))
                AvpDialogButton(label = str(R.string.action_save), primary = true, onClick = {
                    val n = number.toIntOrNull()
                    invalid = (number.isNotBlank() && n == null) ||
                        !directory.save(channel.streamUrl, ChannelLabel(group.trim(), n))
                    if (!invalid) close()
                })
            }
            Text(if (checks.isEmpty()) "No checks recorded" else "Recent channel checks", color = AvpColors.TextPrimary)
            checks.forEach { time ->
                val result = if (time > 0) "Reachable" else "Failed"
                Text(result + "   " + DateFormat.getDateTimeInstance().format(Date(abs(time))), color = AvpColors.TextSecondary)
            }
        }
    }
}
