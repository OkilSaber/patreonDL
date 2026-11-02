package com.patreondl.app

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.patreondl.app.auth.LoginScreen
import com.patreondl.app.auth.SessionState
import com.patreondl.app.data.CreatorEntity
import com.patreondl.app.ui.Cobalt
import com.patreondl.app.ui.CreatorsScreen
import com.patreondl.app.ui.DockTheme
import com.patreondl.app.ui.GalleryScreen
import com.patreondl.app.ui.GalleryViewModel
import com.patreondl.app.ui.MediaViewer
import com.patreondl.app.ui.MainViewModel
import com.patreondl.app.ui.QueueScreen
import com.patreondl.app.ui.SettingsScreen
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            DockTheme { App(viewModel) }
        }
    }
}

private enum class Screen { CREATORS, QUEUE, SETTINGS, GALLERY, VIEWER }

@Composable
private fun App(viewModel: MainViewModel) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val refresh by viewModel.refreshState.collectAsStateWithLifecycle()
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.CREATORS) }
    var previous by rememberSaveable { mutableStateOf(Screen.CREATORS) }
    var galleryCampaign by rememberSaveable { mutableStateOf<String?>(null) }
    var viewerIndex by rememberSaveable { mutableIntStateOf(0) }
    // Hors de l'écran de grille : elle quitte la composition pendant que le lecteur est ouvert.
    val galleryGrid = rememberSaveable(galleryCampaign, saver = LazyGridState.Saver) { LazyGridState() }
    var scrollToViewed by remember { mutableStateOf<Int?>(null) }
    val galleryViewModel: GalleryViewModel = viewModel()
    val gallery by galleryViewModel.ui.collectAsStateWithLifecycle()
    val galleryCreator = galleryCampaign?.let { id -> ui.all.firstOrNull { it.campaignId == id } }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::onFolderChosen)
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val askNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val download = { creators: List<CreatorEntity> ->
        askNotificationsIfNeeded()
        if (viewModel.download(creators)) pickFolder.launch(null)
    }
    val downloadSelection = {
        galleryCreator?.let { creator ->
            askNotificationsIfNeeded()
            if (viewModel.downloadSelection(creator, galleryViewModel.selectedMedia())) pickFolder.launch(null)
            galleryViewModel.clearSelection()
            screen = Screen.GALLERY
        }
        Unit
    }

    when (val state = session) {
        SessionState.Loading -> Box(Modifier.fillMaxSize().background(Cobalt))
        is SessionState.LoggedOut -> {
            LoginScreen(viewModel.baseUrl, state.expired, viewModel::tryLogin)
        }
        SessionState.LoggedIn -> {
            LaunchedEffect(Unit) { viewModel.refresh() }
            BackHandler(enabled = screen != Screen.CREATORS) {
                screen = when {
                    screen == Screen.VIEWER -> Screen.GALLERY
                    screen == Screen.QUEUE -> previous
                    gallery.selecting && screen == Screen.GALLERY -> {
                        galleryViewModel.clearSelection()
                        Screen.GALLERY
                    }
                    else -> Screen.CREATORS
                }
            }
            when (screen) {
                Screen.CREATORS -> CreatorsScreen(
                    ui = ui,
                    refresh = refresh,
                    hasFolder = folder != null,
                    onRefresh = viewModel::refresh,
                    onDownload = download,
                    onPickFolder = { pickFolder.launch(null) },
                    onOpenQueue = {
                        previous = Screen.CREATORS
                        screen = Screen.QUEUE
                    },
                    onOpenSettings = { screen = Screen.SETTINGS },
                    onOpenGallery = { creator ->
                        galleryCampaign = creator.campaignId
                        galleryViewModel.open(creator.campaignId)
                        screen = Screen.GALLERY
                    },
                )
                Screen.QUEUE -> QueueScreen(
                    ui = ui,
                    onClose = { screen = previous },
                    onRemove = { viewModel.remove(it) },
                    onPauseAll = { viewModel.pauseAll() },
                    onResumeAll = { viewModel.resumeAll() },
                    onClearFinished = { viewModel.clearFinished() },
                )
                Screen.GALLERY -> {
                    val creator = galleryCreator
                    if (creator != null) {
                        LaunchedEffect(creator.campaignId) { galleryViewModel.open(creator.campaignId) }
                        LaunchedEffect(scrollToViewed) {
                            val index = scrollToViewed ?: return@LaunchedEffect
                            val visible = snapshotFlow { galleryGrid.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
                            if (visible.none { it.index == index }) galleryGrid.scrollToItem(index)
                            scrollToViewed = null
                        }
                        GalleryScreen(
                            creator = creator,
                            ui = gallery,
                            grid = galleryGrid,
                            active = ui.active,
                            onBack = { screen = Screen.CREATORS },
                            onLoadMore = { galleryViewModel.loadMore() },
                            onOpen = {
                                viewerIndex = it
                                screen = Screen.VIEWER
                            },
                            onToggle = galleryViewModel::toggle,
                            onSelectAll = galleryViewModel::selectAllLoaded,
                            onClearSelection = galleryViewModel::clearSelection,
                            onDownloadSelection = downloadSelection,
                            onDownloadAll = { download(listOf(creator)) },
                            onOpenQueue = {
                                previous = Screen.GALLERY
                                screen = Screen.QUEUE
                            },
                        )
                    }
                }
                Screen.VIEWER -> if (gallery.items.isNotEmpty()) {
                    MediaViewer(
                        ui = gallery,
                        startIndex = viewerIndex.coerceAtMost(gallery.items.lastIndex),
                        onPageChange = { scrollToViewed = it },
                        onBack = { screen = Screen.GALLERY },
                        onLoadMore = { galleryViewModel.loadMore() },
                        onToggle = galleryViewModel::toggle,
                        onDownloadSelection = downloadSelection,
                    )
                } else {
                    LaunchedEffect(Unit) { screen = Screen.GALLERY }
                }
                Screen.SETTINGS -> SettingsScreen(
                    folder = folder,
                    onBack = { screen = Screen.CREATORS },
                    onPickFolder = { pickFolder.launch(null) },
                    onLogout = {
                        screen = Screen.CREATORS
                        viewModel.logout()
                    },
                )
            }
        }
    }
}
