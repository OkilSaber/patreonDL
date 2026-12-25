package com.patreondl.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.patreondl.app.api.AssetKind
import com.patreondl.app.data.CreatorEntity
import com.patreondl.app.data.QueueEntity
import com.patreondl.app.data.SortOrder

@Composable
fun GalleryScreen(
    creator: CreatorEntity,
    ui: GalleryUi,
    grid: LazyGridState,
    active: List<QueueEntity>,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (Int) -> Unit,
    onToggle: (GalleryItem) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onDownloadSelection: () -> Unit,
    onDownloadAll: () -> Unit,
    onOpenQueue: () -> Unit,
    onSort: (SortOrder) -> Unit,
    onDismissNotice: () -> Unit,
) {
    val nearEnd by remember {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= grid.layoutInfo.totalItemsCount - 45
        }
    }
    LaunchedEffect(grid, ui.items.size) {
        snapshotFlow { nearEnd }.collect { if (it) onLoadMore() }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GalleryHeader(creator.name, ui, onBack, onSelectAll, onClearSelection, onDownloadAll, onSort)
        ui.notice?.let { Notice(it, "Fermer", onDismissNotice) }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Adaptive(minSize = 112.dp),
            contentPadding = PaddingValues(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(ui.items, key = { _, item -> item.id }) { index, item ->
                Thumbnail(
                    item = item,
                    selected = item.id in ui.selected,
                    extracting = item.id == ui.extracting,
                    onClick = { if (ui.selecting) onToggle(item) else onOpen(index) },
                    onLongClick = { onToggle(item) },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryFooter(ui, onLoadMore) }
        }
        when {
            ui.selecting -> Column(Modifier.fillMaxWidth().background(Ink).navigationBarsPadding()) {
                Button(
                    onClick = onDownloadSelection,
                    shape = Square,
                    modifier = Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 48.dp),
                ) {
                    Text("Télécharger ${ui.selected.size} ${mediaWord(ui.selected.size)}", style = MaterialTheme.typography.labelLarge)
                }
            }
            active.isNotEmpty() -> Dock(active, onOpenQueue)
            else -> Spacer(Modifier.navigationBarsPadding())
        }
    }
}

fun mediaWord(count: Int) = if (count > 1) "médias" else "média"

@Composable
private fun GalleryHeader(
    name: String,
    ui: GalleryUi,
    onBack: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onDownloadAll: () -> Unit,
    onSort: (SortOrder) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Cobalt).statusBarsPadding().padding(bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = if (ui.selecting) onClearSelection else onBack) {
                if (ui.selecting) {
                    Icon(Icons.Filled.Close, "Annuler la sélection", tint = Color.White)
                } else {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White)
                }
            }
            Spacer(Modifier.weight(1f))
            if (ui.folder == null) OutlinedButton(
                onClick = if (ui.selecting) onSelectAll else onDownloadAll,
                shape = Square,
                border = BorderStroke(1.dp, Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    if (ui.selecting) "Tout sélectionner" else "Tout télécharger",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }
        Text(
            if (ui.selecting) "${ui.selected.size} ${if (ui.selected.size > 1) "sélectionnés" else "sélectionné"}" else ui.folder?.name ?: name,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    ui.folder != null -> "${ui.items.size} ${if (ui.items.size > 1) "fichiers" else "fichier"} · $name"
                    ui.selecting -> "Touche d'autres médias pour les ajouter."
                    else -> "Appui long pour sélectionner."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
            if (ui.folder == null && !ui.selecting) SortMenu(ui.sort, onSort)
        }
    }
}

@Composable
private fun SortMenu(sort: SortOrder, onSort: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(sort.label, style = MaterialTheme.typography.labelLarge, color = Color.White)
            Icon(Icons.Filled.ArrowDropDown, "Changer le tri", tint = Color.White)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortOrder.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.label, style = MaterialTheme.typography.bodyMedium) },
                    trailingIcon = { if (choice == sort) Icon(Icons.Filled.Check, "Tri actuel") },
                    onClick = {
                        open = false
                        onSort(choice)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumbnail(item: GalleryItem, selected: Boolean, extracting: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val asset = item.media.asset
    val line = LocalDockColors.current.line
    Box(
        Modifier.padding(2.dp).aspectRatio(1f).background(line)
            .then(if (selected) Modifier.border(3.dp, Cobalt) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        val thumbnail = item.thumb
        var failed by remember(thumbnail) { mutableStateOf(false) }
        if (item.isArchive) {
            ArchiveTile(item, extracting)
        } else if (thumbnail != null && !failed) {
            AsyncImage(
                model = thumbnail,
                contentDescription = item.name ?: item.media.postTitle,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize().padding(if (selected) 3.dp else 0.dp),
            )
        } else {
            Text(
                item.name ?: "Fichier",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(if (asset.kind.isPlayable) Alignment.BottomCenter else Alignment.Center).padding(8.dp),
            )
        }
        if (asset.kind.isPlayable) {
            Badge(Modifier.align(Alignment.Center), Ink) {
                Icon(Icons.Filled.PlayArrow, if (asset.kind == AssetKind.AUDIO) "Audio" else "Vidéo", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        when {
            selected -> Badge(Modifier.align(Alignment.TopEnd).padding(6.dp), Cobalt) {
                Icon(Icons.Filled.Check, "Sélectionné", tint = Color.White, modifier = Modifier.size(16.dp))
            }
            item.saved -> Badge(Modifier.align(Alignment.TopEnd).padding(6.dp), Ink) {
                Icon(Icons.Filled.Check, "Déjà téléchargé", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ArchiveTile(item: GalleryItem, extracting: Boolean) {
    // La première vignette disponible sert de couverture au dossier.
    val cover = item.contents?.firstNotNullOfOrNull { it.thumb }
    Box(Modifier.fillMaxSize()) {
        if (cover != null) {
            AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (extracting) {
            CircularProgressIndicator(
                Modifier.align(Alignment.Center).size(24.dp),
                color = MaterialTheme.colorScheme.onBackground,
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                "ZIP",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Ink).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(
                item.name ?: "Archive",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.contents?.let {
                Text(
                    "${it.size} ${if (it.size > 1) "fichiers" else "fichier"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedOnInk,
                )
            }
        }
    }
}

@Composable
private fun Badge(modifier: Modifier, color: Color, content: @Composable () -> Unit) {
    Box(modifier.size(28.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun GalleryFooter(ui: GalleryUi, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        when {
            ui.loading -> CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onBackground, strokeWidth = 2.dp)
            ui.failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Impossible de charger la suite.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onRetry, shape = Square, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                    Text("Réessayer", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
                }
            }
            ui.items.isEmpty() -> Text(
                "Aucun média accessible avec ton palier pour l'instant.",
                style = MaterialTheme.typography.bodyMedium,
                color = LocalDockColors.current.muted,
                textAlign = TextAlign.Center,
            )
            ui.reachedEnd -> Text(
                "${ui.items.size} ${mediaWord(ui.items.size)}",
                style = MaterialTheme.typography.bodySmall,
                color = LocalDockColors.current.muted,
            )
        }
    }
}
