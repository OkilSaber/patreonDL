package com.patreondl.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.patreondl.app.data.QueueEntity
import com.patreondl.app.data.QueueStatus
import com.patreondl.app.data.displayName
import com.patreondl.app.download.percent

@Composable
fun QueueScreen(
    ui: CreatorsUi,
    onClose: () -> Unit,
    onRemove: (QueueEntity) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onClearFinished: () -> Unit,
) {
    val running = ui.active.filter { it.status == QueueStatus.RUNNING }
    val waiting = ui.active.filter { it.status != QueueStatus.RUNNING }
    val canPause = ui.active.any { it.status != QueueStatus.PAUSED }
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Réduire", tint = Color.White) }
        }
        Text(
            "File de téléchargement",
            style = MaterialTheme.typography.displaySmall,
            color = Color.White,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (ui.queue.isEmpty()) {
                item {
                    Text(
                        "Rien en cours. Touche DL sur un créateur pour commencer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedOnInk,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(running, key = { it.campaignId }) { RunningCard(it, onRemove) }
            items(waiting, key = { it.campaignId }) { WaitingRow(it, onRemove) }
            if (ui.finished.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Terminé", style = MaterialTheme.typography.labelMedium, color = MutedOnInk, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearFinished, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Effacer", style = MaterialTheme.typography.labelLarge, color = Color.White)
                        }
                    }
                }
                items(ui.finished, key = { it.campaignId }) { FinishedRow(it) }
            }
        }
        if (ui.active.isNotEmpty()) {
            OutlinedButton(
                onClick = if (canPause) onPauseAll else onResumeAll,
                shape = Square,
                border = BorderStroke(1.dp, Color.White),
                modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp),
            ) {
                Text(
                    if (canPause) "Tout mettre en pause" else "Tout reprendre",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }
    }
}

private fun progressLine(entry: QueueEntity): String = buildString {
    val unit = if (entry.selectionOf != null) "médias" else "posts"
    entry.postsTotal?.let { append("${entry.postsDone} de $it $unit") } ?: append("${entry.postsDone} $unit")
    if (entry.selectionOf == null) append(" · ${entry.filesDone} fichiers")
    if (entry.skipped > 0) append(" · ${entry.skipped} ignorés")
    if (entry.failed > 0) append(" · ${entry.failed} échecs")
}

@Composable
private fun RunningCard(entry: QueueEntity, onRemove: (QueueEntity) -> Unit) {
    val percent = entry.percent()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Cobalt).padding(start = 14.dp, top = 6.dp, bottom = 14.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                entry.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            percent?.let { Text("$it %", style = MaterialTheme.typography.labelLarge, color = Color.White) }
            IconButton(onClick = { onRemove(entry) }) { Icon(Icons.Filled.Close, "Arrêter ${entry.name}", tint = Color.White) }
        }
        ProgressBar(percent, Modifier.fillMaxWidth().padding(end = 10.dp, bottom = 8.dp).height(6.dp), Ink)
        Text(progressLine(entry), style = MaterialTheme.typography.bodySmall, color = Color.White)
    }
}

@Composable
private fun WaitingRow(entry: QueueEntity, onRemove: (QueueEntity) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp).background(Ink),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 8.dp)) {
            Text(entry.displayName, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                entry.message ?: if (entry.status == QueueStatus.PAUSED) "En pause" else "En attente",
                style = MaterialTheme.typography.bodySmall,
                color = MutedOnInk,
            )
        }
        IconButton(onClick = { onRemove(entry) }) { Icon(Icons.Filled.Close, "Retirer ${entry.name}", tint = Color.White) }
    }
}

@Composable
private fun FinishedRow(entry: QueueEntity) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val failed = entry.status == QueueStatus.FAILED
        Icon(if (failed) Icons.Filled.Close else Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.displayName, style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (failed) entry.message.orEmpty() else progressLine(entry), style = MaterialTheme.typography.bodySmall, color = MutedOnInk)
        }
    }
}
