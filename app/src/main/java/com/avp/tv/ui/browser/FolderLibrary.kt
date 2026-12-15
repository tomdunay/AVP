package com.avp.tv.ui.browser

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.*
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.*

@Composable
internal fun FolderLibrary(
    files: List<NetworkFileItem>, path: String, history: Map<String, WatchHistoryEntity>,
    onPlay: (NetworkFileItem) -> Unit, dismiss: () -> Unit
) {
    var seasons by remember(files, path) { mutableStateOf(emptyMap<String, List<NetworkFileItem>>()) }
    var recent by remember(files) { mutableStateOf(emptyList<NetworkFileItem>()) }
    LaunchedEffect(files, path) {
        val sorted = withContext(Dispatchers.Default) {
            Episodes.seasons(files, path) to files.filter { it.isVideo }.sortedByDescending { it.lastModifiedMs }
        }
        seasons = sorted.first
        recent = sorted.second
    }
    AvpContextDialog(str(R.string.library), width = 560.dp, onDismiss = dismiss) { focus ->
        AvpDialogActionRow(Icons.Rounded.Close, str(R.string.action_close), modifier = Modifier.focusRequester(focus), onClick = dismiss)
        LazyColumn(Modifier.weight(1f, false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            seasons.forEach { (season, episodes) ->
                val unseen = episodes.filterNot { history[it.fullUri].isWatched() }
                item {
                    Text(season + "   " + (episodes.size - unseen.size) + "/" + episodes.size, color = AvpColors.Secondary)
                    unseen.firstOrNull()?.let { next ->
                        AvpDialogActionRow(Icons.Rounded.PlayArrow, str(R.string.next_unwatched) + "   " +
                            Episodes.parse(next.name, path)?.label.orEmpty()) { onPlay(next) }
                    }
                }
            }
            item { Text(str(if (recent.isEmpty()) R.string.no_supported_here else R.string.recent_added), color = AvpColors.Secondary) }
            items(recent) { file ->
                AvpDialogActionRow(if (history[file.fullUri].isWatched()) Icons.Rounded.CheckCircle else Icons.Rounded.Movie,
                    file.name) { onPlay(file) }
            }
        }
    }
}
