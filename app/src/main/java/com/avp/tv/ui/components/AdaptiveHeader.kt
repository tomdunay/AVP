package com.avp.tv.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Keep the title and Back action reachable even with long translations or a narrow display. */
@Composable
fun AdaptiveHeader(
    heading: @Composable RowScope.() -> Unit,
    actionsModifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit
) {
    val gap = Arrangement.spacedBy(10.dp)
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 620.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically, content = heading)
                Row(Modifier.fillMaxWidth().then(actionsModifier).horizontalScroll(scroll).padding(4.dp),
                    gap, Alignment.CenterVertically, content = actions)
            }
        } else {
            Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically) {
                heading()
                Row(Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * 0.72f).then(actionsModifier).horizontalScroll(scroll).padding(4.dp),
                    gap, Alignment.CenterVertically, content = actions)
            }
        }
    }
}
