package com.patreondl.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.SessionExpiredException
import com.patreondl.app.data.ArchiveDisplay
import com.patreondl.app.data.ArchiveEntryEntity
import com.patreondl.app.data.SavedFileEntity
import com.patreondl.app.data.SortOrder
import com.patreondl.app.download.ArchiveException
import com.patreondl.app.download.ArchiveExtractor
import com.patreondl.app.download.FileNames
import com.patreondl.app.download.SelectedMedia
import com.patreondl.app.graph
import com.patreondl.app.media.prefetch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class GalleryUi(
    val items: List<GalleryItem> = emptyList(),
    val selected: Set<String> = emptySet(),
    val loading: Boolean = true,
    val reachedEnd: Boolean = false,
    val failed: Boolean = false,
    val sort: SortOrder = SortOrder.NEWEST,
    /** Archive ouverte comme un dossier : [items] est alors son contenu. */
    val folder: GalleryItem? = null,
    val extracting: String? = null,
    val notice: String? = null,
) {
    val selecting: Boolean get() = selected.isNotEmpty()
}

/** Parcourt les posts du créateur au fil du défilement. Les liens signés expirent : la liste n'est pas gardée sur disque. */
class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private data class Source(
        val creatorFolder: String = "",
        val media: List<SelectedMedia> = emptyList(),
        val selected: Set<String> = emptySet(),
        val loading: Boolean = true,
        val reachedEnd: Boolean = false,
        val failed: Boolean = false,
        val folderId: String? = null,
        val extracting: String? = null,
        val notice: String? = null,
    )

    private val graph = application.graph
    private val dao = graph.database.dao()
    private val settings = graph.settings.state
    private var campaignId: String? = null
    private var next: String? = null
    private var loadJob: Job? = null
    private var prefetchJob: Job? = null

    private val source = MutableStateFlow(Source())
    private val saved = dao.savedFiles().map(::byId)
    private val archives = dao.archiveEntries().map(::pathsById)

    val ui: StateFlow<GalleryUi> = combine(source, saved, archives, settings) { source, saved, archives, settings ->
        val items = galleryItems(source.media, saved, archives, settings.archiveDisplay, source.creatorFolder)
        val folder = source.folderId?.let { id -> items.firstOrNull { it.id == id && it.contents != null } }
        GalleryUi(
            items = folder?.contents ?: items,
            selected = source.selected - saved.keys,
            loading = source.loading && folder == null,
            reachedEnd = source.reachedEnd || folder != null,
            failed = source.failed && folder == null,
            sort = settings.sort,
            folder = folder,
            extracting = source.extracting,
            notice = source.notice,
        )
    }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUi())

    fun open(campaign: String, creatorName: String) {
        if (campaignId == campaign) {
            closeFolder()
            return
        }
        campaignId = campaign
        source.value = Source(creatorFolder = FileNames.sanitize(creatorName, "Créateur $campaign"))
        reload()
    }

    /** Contrairement à [open], laisse ouverte l'archive en cours de consultation. */
    fun restore(campaign: String, creatorName: String) {
        if (campaignId != campaign) open(campaign, creatorName)
    }

    private fun reload() {
        loadJob?.cancel()
        prefetchJob?.cancel()
        next = null
        source.update { Source(creatorFolder = it.creatorFolder) }
        loadMore(force = true)
    }

    fun setSort(sort: SortOrder) {
        if (settings.value.sort == sort) return
        viewModelScope.launch {
            graph.settings.update { it.copy(sort = sort) }
            reload()
        }
    }

    fun loadMore(force: Boolean = false) {
        val campaign = campaignId ?: return
        val state = source.value
        if (!force && (state.loading || state.reachedEnd || state.folderId != null)) return
        source.update { it.copy(loading = true, failed = false) }
        loadJob = viewModelScope.launch {
            try {
                val page = graph.api.posts(campaign, next, settings.value.sort.apiValue)
                val media = page.items.filter { it.canView }.flatMap { post ->
                    post.assets.map { asset -> SelectedMedia(post.id, post.title, post.publishedAt, asset) }
                }
                next = page.next
                source.update {
                    it.copy(media = (it.media + media).distinctBy(::mediaId), loading = false, reachedEnd = page.next == null)
                }
                prefetch(media)
            } catch (error: CancellationException) {
                throw error
            } catch (_: SessionExpiredException) {
                graph.session.expire()
            } catch (_: Exception) {
                source.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    private fun prefetch(media: List<SelectedMedia>) {
        val previous = prefetchJob
        prefetchJob = viewModelScope.launch(Dispatchers.Default) {
            previous?.join()
            val saved = byId(dao.savedFilesOf(media.map { it.postId }.distinct()))
            val items = galleryItems(media, saved, emptyMap(), settings.value.archiveDisplay, source.value.creatorFolder)
            graph.thumbnails.prefetch(items.mapNotNull { it.thumb })
        }
    }

    /** Ouvre une archive comme un dossier, après l'avoir extraite si elle date d'avant cette fonction. */
    fun openArchive(item: GalleryItem) {
        if (item.contents != null) {
            source.update { it.copy(folderId = item.id, selected = emptySet()) }
            return
        }
        val path = item.localPath ?: return
        if (source.value.extracting != null) return
        source.update { it.copy(extracting = item.id, notice = null) }
        viewModelScope.launch {
            val problem = extract(item, path)
            val opens = problem == null && settings.value.archiveDisplay == ArchiveDisplay.FOLDER
            source.update {
                // La galerie a pu changer de créateur ou de tri pendant l'extraction.
                if (it.extracting != item.id) it else it.copy(extracting = null, notice = problem, folderId = if (opens) item.id else null)
            }
        }
    }

    private suspend fun extract(item: GalleryItem, path: String): String? = try {
        val file = dao.savedFile(item.media.postId, item.media.asset.key)
        val relative = file?.path ?: path
        val dir = withContext(Dispatchers.IO) { graph.local.existingDir(path.removeSuffix("/$relative")) }
        if (dir == null) {
            "L'archive n'est plus dans ton dossier."
        } else {
            val paths = ArchiveExtractor.extract(dir, relative)
            graph.ledger.saveArchive(item.media.postId, item.media.asset.key, paths)
            null
        }
    } catch (error: ArchiveException) {
        "Archive ${error.message}."
    } catch (_: IOException) {
        "Impossible d'écrire dans ton dossier."
    }

    fun closeFolder() = source.update { it.copy(folderId = null) }

    fun dismissNotice() = source.update { it.copy(notice = null) }

    fun toggle(item: GalleryItem) {
        if (item.saved) return
        source.update { state ->
            state.copy(selected = if (item.id in state.selected) state.selected - item.id else state.selected + item.id)
        }
    }

    fun selectAllLoaded() {
        val items = ui.value.items.filterNot { it.saved }.map { it.id }.toSet()
        source.update { it.copy(selected = items) }
    }

    fun clearSelection() = source.update { it.copy(selected = emptySet()) }

    fun selectedMedia(): List<SelectedMedia> {
        val selected = ui.value.selected
        return source.value.media.filter { mediaId(it) in selected }
    }

    private fun byId(files: List<SavedFileEntity>) = files.associateBy { it.itemId + "/" + it.fileKey }

    private fun pathsById(entries: List<ArchiveEntryEntity>) =
        entries.groupBy({ it.itemId + "/" + it.archiveKey }, { it.path })
}

val AssetKind.isPlayable: Boolean
    get() = this == AssetKind.VIDEO_FILE || this == AssetKind.VIDEO_HLS || this == AssetKind.AUDIO
