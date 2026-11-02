package com.patreondl.app.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.RemoteAsset
import com.patreondl.app.graph

/** Un média par écran, avec défilement vertical. La suite se charge en approchant de la fin. */
@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaViewer(
    ui: GalleryUi,
    startIndex: Int,
    onPageChange: (Int) -> Unit,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onToggle: (GalleryItem) -> Unit,
    onDownloadSelection: () -> Unit,
) {
    val pager = rememberPagerState(initialPage = startIndex) { ui.items.size }
    var zoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { page ->
            zoomed = false
            onPageChange(page)
            if (page >= ui.items.size - 6) onLoadMore()
        }
    }
    LaunchedEffect(ui.items.size) {
        if (pager.currentPage >= ui.items.size - 6) onLoadMore()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 1,
            key = { ui.items.getOrNull(it)?.id ?: it },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = ui.items.getOrNull(page) ?: return@VerticalPager
            MediaPage(item.media.asset, isCurrent = page == pager.settledPage, pager, onZoomChange = { zoomed = it })
        }
        ui.items.getOrNull(pager.currentPage)?.let { item ->
            ViewerOverlay(item, ui, pager.currentPage, onBack, onToggle, onDownloadSelection)
        }
    }
}

@Composable
private fun ViewerOverlay(
    item: GalleryItem,
    ui: GalleryUi,
    page: Int,
    onBack: () -> Unit,
    onToggle: (GalleryItem) -> Unit,
    onDownloadSelection: () -> Unit,
) {
    val scrim = Color(0x99000000)
    val selected = item.id in ui.selected
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(scrim).statusBarsPadding().padding(start = 4.dp, end = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(
                    item.media.postTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${page + 1} sur ${ui.items.size}${if (ui.reachedEnd) "" else "+"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                )
            }
        }
        Box(Modifier.weight(1f))
        Row(
            Modifier.fillMaxWidth().background(scrim).navigationBarsPadding().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (item.saved) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, null, tint = Color.White)
                    Text(" Déjà téléchargé", style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            } else {
                Button(
                    onClick = { onToggle(item) },
                    shape = Square,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) Color.White else Ink,
                        contentColor = if (selected) Cobalt else Color.White,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(if (selected) "Sélectionné" else "Sélectionner", style = MaterialTheme.typography.labelLarge)
                }
            }
            if (ui.selecting) {
                Button(onClick = onDownloadSelection, shape = Square, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Télécharger ${ui.selected.size}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaPage(asset: RemoteAsset, isCurrent: Boolean, pager: PagerState, onZoomChange: (Boolean) -> Unit) {
    when {
        asset.kind == AssetKind.IMAGE -> ZoomableImage(asset, isCurrent, onZoomChange)
        asset.kind.isPlayable -> if (isCurrent) {
            MediaPlayer(asset)
        } else {
            AsyncImage(
                model = asset.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        else -> FilePage(asset)
    }
}

@Composable
private fun ZoomableImage(asset: RemoteAsset, isCurrent: Boolean, onZoomChange: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
        onZoomChange(false)
    }
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            scale = 1f
            offset = Offset.Zero
        }
    }
    val state = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
        onZoomChange(scale > 1f)
    }
    AsyncImage(
        model = asset.previewUrl,
        contentDescription = asset.name,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) {
                        reset()
                    } else {
                        scale = 2.5f
                        onZoomChange(true)
                    }
                })
            }
            .transformable(state, canPan = { scale > 1f })
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

/** Un seul lecteur vit à la fois : il est créé pour la page affichée et libéré dès qu'on la quitte. */
@OptIn(UnstableApi::class)
@Composable
private fun MediaPlayer(asset: RemoteAsset) {
    val context = LocalContext.current
    var failed by remember(asset.url) { mutableStateOf(false) }
    val player = remember(asset.url) {
        val http = context.graph.http
        val dataSource = OkHttpDataSource.Factory(http.client)
            .setDefaultRequestProperties(mapOf("Referer" to http.base.toString()))
        val item = MediaItem.Builder().setUri(asset.url).apply {
            if (asset.kind == AssetKind.VIDEO_HLS) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(dataSource))
            .build()
            .apply {
                setMediaItem(item)
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                prepare()
            }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    if (failed) {
        Message(
            if (asset.kind == AssetKind.AUDIO) "Cet audio ne peut pas être lu ici." else "Cette vidéo ne peut pas être lue ici.",
            asset.name,
        )
    } else {
        Box(Modifier.fillMaxSize()) {
            if (asset.kind == AssetKind.AUDIO && asset.thumbnailUrl != null) {
                AsyncImage(asset.thumbnailUrl, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(vertical = 84.dp),
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        this.player = player
                        // L'audio n'a pas d'image : ses commandes restent affichées.
                        if (asset.kind == AssetKind.AUDIO) {
                            controllerShowTimeoutMs = 0
                            controllerHideOnTouch = false
                            showController()
                        } else {
                            controllerShowTimeoutMs = 2_500
                        }
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                onRelease = { it.player = null },
            )
            if (asset.kind == AssetKind.AUDIO) {
                Text(
                    asset.name ?: "Audio",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopCenter).padding(start = 24.dp, end = 24.dp, top = 180.dp),
                )
            }
        }
    }
}

@Composable
private fun FilePage(asset: RemoteAsset) {
    Message("Aperçu indisponible pour ce fichier.", asset.name)
}

@Composable
private fun Message(text: String, name: String?) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        name?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MutedOnInk,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
