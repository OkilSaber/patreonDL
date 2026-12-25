package com.patreondl.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.patreondl.app.data.CreatorEntity
import com.patreondl.app.data.QueueEntity
import com.patreondl.app.data.QueueStatus
import com.patreondl.app.data.displayName
import com.patreondl.app.download.percent
import com.patreondl.app.update.Release
import com.patreondl.app.update.UpdateState
import java.io.File

val Square = RoundedCornerShape(0.dp)

@Composable
fun CreatorsScreen(
    ui: CreatorsUi,
    refresh: RefreshState,
    hasFolder: Boolean,
    onRefresh: () -> Unit,
    onDownload: (List<CreatorEntity>) -> Unit,
    onPickFolder: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGallery: (CreatorEntity) -> Unit,
    update: UpdateState,
    onDownloadUpdate: (Release) -> Unit,
    onInstallUpdate: (File) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.weight(1f)) {
            item { Hero(ui, refresh, onRefresh, onDownload, onOpenSettings) }
            updateNotice(update, onDownloadUpdate, onInstallUpdate)
            if (!hasFolder) {
                item {
                    Notice("Choisis où ranger tes fichiers.", "Choisir", onPickFolder)
                }
            }
            when (refresh) {
                RefreshState.OFFLINE -> item { Notice("Pas de connexion. La liste n'est peut-être pas à jour.", "Réessayer", onRefresh) }
                RefreshState.ERROR -> item { Notice("Patreon a renvoyé une réponse inattendue.", "Réessayer", onRefresh) }
                else -> Unit
            }
            if (ui.isEmpty) {
                item { EmptyList(loading = refresh == RefreshState.LOADING) }
            }
            if (ui.toDownload.isNotEmpty()) {
                item { SectionTitle("À télécharger") }
                items(ui.toDownload, key = { it.campaignId }) { creator ->
                    val failure = ui.finished.firstOrNull { it.campaignId == creator.campaignId && it.status == QueueStatus.FAILED }
                    CreatorRow(creator, failure?.message ?: todoLabel(creator), failure != null, true, { onOpenGallery(creator) }) { onDownload(listOf(creator)) }
                }
            }
            if (ui.upToDate.isNotEmpty()) {
                item { SectionTitle("À jour") }
                items(ui.upToDate, key = { it.campaignId }) { creator ->
                    CreatorRow(creator, doneLabel(creator), false, false, { onOpenGallery(creator) }) { onDownload(listOf(creator)) }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        if (ui.active.isNotEmpty()) {
            Dock(ui.active, onOpenQueue)
        } else {
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

private fun LazyListScope.updateNotice(update: UpdateState, onDownload: (Release) -> Unit, onInstall: (File) -> Unit) {
    when (update) {
        is UpdateState.Available -> item {
            Notice("La version ${update.release.version} est disponible.", "Télécharger") { onDownload(update.release) }
        }
        is UpdateState.Downloading -> item {
            Notice("Téléchargement de la version ${update.release.version}" + (update.percent?.let { " · $it %" } ?: ""), null) {}
        }
        is UpdateState.Ready -> item {
            Notice("La version ${update.release.version} est prête.", "Installer") { onInstall(update.file) }
        }
        is UpdateState.Failed -> update.release?.let { release -> item { Notice(update.message, "Réessayer") { onDownload(release) } } }
        else -> Unit
    }
}

private fun plural(count: Int, one: String, many: String) = if (count > 1) "$count $many" else "$count $one"

private fun todoLabel(creator: CreatorEntity): String {
    val free = if (creator.isFree) " · gratuit" else ""
    return when {
        creator.lastCompleteAt == null && creator.totalPosts != null ->
            plural(creator.totalPosts, "post", "posts") + ", jamais téléchargé" + free
        creator.lastCompleteAt == null -> "Jamais téléchargé$free"
        creator.moreThanCounted -> "Plus de ${creator.newPosts} nouveaux posts$free"
        else -> plural(creator.newPosts, "nouveau post", "nouveaux posts") + free
    }
}

private fun doneLabel(creator: CreatorEntity): String {
    val free = if (creator.isFree) " · gratuit" else ""
    return (creator.totalPosts?.let { plural(it, "post", "posts") } ?: "À jour") + free
}

@Composable
private fun Hero(
    ui: CreatorsUi,
    refresh: RefreshState,
    onRefresh: () -> Unit,
    onDownload: (List<CreatorEntity>) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val waiting = ui.toDownload.size
    val title = when {
        ui.isEmpty && refresh == RefreshState.LOADING -> "Recherche de tes créateurs"
        ui.isEmpty -> "Aucun créateur pour l'instant"
        waiting == 0 && ui.active.isNotEmpty() -> "Téléchargement en cours"
        waiting == 0 -> "Tout est à jour"
        waiting == 1 -> "1 créateur a du nouveau"
        else -> "$waiting créateurs ont du nouveau"
    }
    Column(Modifier.fillMaxWidth().background(Cobalt).statusBarsPadding().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("PatreonDL", style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.weight(1f))
            if (refresh == RefreshState.LOADING) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Actualiser", tint = Color.White) }
            }
            IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "Réglages", tint = Color.White) }
        }
        Text(
            title,
            style = MaterialTheme.typography.displaySmall,
            color = Color.White,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
        )
        if (waiting > 0) {
            Button(
                onClick = { onDownload(ui.toDownload) },
                shape = Square,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Cobalt),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp).heightIn(min = 48.dp),
            ) { Text("Tout mettre à jour", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = LocalDockColors.current.muted,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp),
    )
}

@Composable
private fun CreatorRow(
    creator: CreatorEntity,
    label: String,
    isError: Boolean,
    primary: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = creator.avatarUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(CircleShape).background(LocalDockColors.current.line),
        )
        Column(Modifier.weight(1f)) {
            Text(creator.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else LocalDockColors.current.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (primary) {
            Button(onClick = onDownload, shape = Square, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isError) "Reprendre" else "DL", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Icon(Icons.Filled.Check, "À jour", tint = LocalDockColors.current.muted, modifier = Modifier.size(20.dp))
            OutlinedButton(
                onClick = onDownload,
                shape = Square,
                border = BorderStroke(1.dp, LocalDockColors.current.muted),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("DL", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground) }
        }
    }
}

@Composable
fun Notice(text: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        if (action != null) OutlinedButton(
            onClick = onAction,
            shape = Square,
            border = BorderStroke(1.dp, LocalDockColors.current.muted),
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun EmptyList(loading: Boolean) {
    Text(
        if (loading) "Ça ne prend que quelques secondes." else "Les créateurs que tu soutiens sur Patreon apparaîtront ici.",
        style = MaterialTheme.typography.bodyMedium,
        color = LocalDockColors.current.muted,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
fun Dock(active: List<QueueEntity>, onOpen: () -> Unit) {
    val current = active.firstOrNull { it.status == QueueStatus.RUNNING } ?: active.first()
    val others = active.size - 1
    val percent = current.percent()
    Column(Modifier.fillMaxWidth().background(Ink).clickable(onClick = onOpen).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    current.displayName + statusSuffix(current, percent),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (others > 0) plural(others, "autre en attente", "autres en attente") else "File de téléchargement",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedOnInk,
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.KeyboardArrowUp, "Ouvrir la file", tint = Color.White)
            }
        }
        ProgressBar(percent, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp).height(4.dp), LineOnInk)
    }
}

fun statusSuffix(entry: QueueEntity, percent: Int?): String = when (entry.status) {
    QueueStatus.PAUSED -> " · en pause"
    QueueStatus.RUNNING -> percent?.let { " · $it %" } ?: " · démarrage"
    QueueStatus.QUEUED -> " · en attente"
    else -> ""
}

@Composable
fun ProgressBar(percent: Int?, modifier: Modifier, track: Color) {
    if (percent != null) {
        LinearProgressIndicator(
            progress = { percent / 100f },
            modifier = modifier,
            color = Color.White,
            trackColor = track,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(modifier = modifier, color = Color.White, trackColor = track, gapSize = 0.dp)
    }
}
